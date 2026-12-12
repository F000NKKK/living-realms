package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Cold, bounded multi-partition resident checkpoint. Each partition embeds
 * an ordinary LRCT record; the outer checksum binds its storage locality.
 * Runtime handles are never serialized. A committed position may differ from
 * locality while a migration is pending. Version 2 binds a world-wide
 * demographic clock and pending births independently of storage placement.
 */
public final class CitizenSpatialArchive {
    private static final int MAGIC = 0x4c525350; // LRSP
    private static final int VERSION = 2;
    public static final int MAX_PARTITIONS = 4096;
    private static final int MAX_PARTITION_BYTES = 65536;
    private static final int MAX_DIMENSION_LENGTH = 256;
    public static final int MAX_PENDING_BIRTHS = MAX_PARTITIONS * CitizenBirthQueue.MAX_PENDING;

    public record Partition(Option<CitizenRegion> locality, List<CitizenPosition.State> citizens) {
        public Partition {
            requireNonNull(locality);
            citizens = List.copyOf(citizens);
        }
    }

    public record Snapshot(int blocksPerRegion, List<Partition> partitions,
            long day, List<CitizenBirthEvent> births) {
        public Snapshot(int blocksPerRegion, List<Partition> partitions) {
            this(blocksPerRegion, partitions, 0, List.of());
        }

        public Snapshot {
            partitions = List.copyOf(partitions);
            births = List.copyOf(births);
        }
    }

    private CitizenSpatialArchive() {}

    static void validate(Snapshot snapshot) throws IOException {
        requireNonNull(snapshot);
        if (snapshot.blocksPerRegion() <= 0) throw new IOException("Invalid spatial region width");
        if (snapshot.partitions().size() > MAX_PARTITIONS) throw new IOException("Too many citizen partitions");
        if (snapshot.day() < 0) throw new IOException("Invalid demographic day");
        if (snapshot.births().size() > MAX_PENDING_BIRTHS) throw new IOException("Too many pending births");
        var ids = new HashMap<UUID, UUID>();
        for (var partition : snapshot.partitions()) {
            if (partition.locality() instanceof Some<CitizenRegion>(var region)) {
                if (region.blocksPerRegion() != snapshot.blocksPerRegion()
                        || region.dimension().toString().length() > MAX_DIMENSION_LENGTH) {
                    throw new IOException("Invalid partition locality");
                }
            }
            if (partition.citizens().size() > CitizenPopulation.MAX_ADMISSION_ROWS) {
                throw new IOException("Too many residents in one partition");
            }
            for (var state : partition.citizens()) {
                var identity = state.identity();
                if (identity.citizen() == null || identity.settlement() == null || ids.putIfAbsent(identity.citizen(), identity.settlement()) != null) {
                    throw new IOException("Invalid or duplicate global citizen identity");
                }
            }
        }
        if (snapshot.births().size() > MAX_PARTITIONS * CitizenPopulation.MAX_ADMISSION_ROWS - ids.size()) {
            throw new IOException("Spatial archive capacity overcommitted by pending births");
        }
        var children = new HashSet<UUID>();
        var mothers = new HashSet<UUID>();
        for (var event : snapshot.births()) {
            if (!children.add(event.id()) || !mothers.add(event.mother()) || ids.containsKey(event.id())
                    || !event.settlement().equals(ids.get(event.mother()))
                    || !event.settlement().equals(ids.get(event.father()))
                    || event.conceivedDay() > snapshot.day()
                    || !CitizenBirthEvent.schedule(event.settlement(), event.mother(), event.father(),
                            event.conceivedDay()).equals(event)) {
                throw new IOException("Inconsistent pending spatial birth");
            }
        }
    }

    /** Validate before opening a temporary file; replace the whole generation atomically. */
    public static void save(Path path, Snapshot snapshot) throws IOException {
        requireNonNull(path);
        validate(snapshot);
        AtomicFile.replace(path, output -> {
            var writer = new Writer(output, snapshot.blocksPerRegion(), snapshot.partitions().size());
            for (var partition : snapshot.partitions()) writer.writePartition(partition);
            writer.writeDemography(snapshot.day(), snapshot.births().size());
            for (var event : snapshot.births()) writer.writeBirth(event);
            writer.finish();
        });
    }

    /** Shared current-format encoder; the enclosing atomic transaction owns the stream. */
    static final class Writer {
        private final java.io.OutputStream output;
        private final CRC32C checksum = new CRC32C();
        private final DataOutputStream data;
        private final int width;

        Writer(java.io.OutputStream output, int width, int partitions) throws IOException {
            this.output = output;
            this.width = width;
            if (width <= 0 || partitions < 0 || partitions > MAX_PARTITIONS) {
                throw new IOException("Invalid spatial archive header");
            }
            data = new DataOutputStream(new CheckedOutputStream(output, checksum));
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            data.writeInt(width);
            data.writeInt(partitions);
        }

        void writePartition(Partition partition) throws IOException {
            if (partition.locality() instanceof Some<CitizenRegion>(var region)) {
                if (region.blocksPerRegion() != width || region.dimension().toString().length() > MAX_DIMENSION_LENGTH) {
                    throw new IOException("Invalid partition locality");
                }
                data.writeByte(1);
                data.writeUTF(region.dimension().toString());
                data.writeInt(region.x());
                data.writeInt(region.z());
            } else {
                data.writeByte(0);
            }
            var bytes = new ByteArrayOutputStream();
            CitizenArchiveFile.writeSnapshot(bytes,
                    new CitizenArchiveFile.Snapshot(partition.citizens(), List.of(), 0));
            if (bytes.size() > MAX_PARTITION_BYTES) throw new IOException("Citizen partition payload too large");
            data.writeInt(bytes.size());
            bytes.writeTo(data);
        }

        void writeDemography(long day, int pending) throws IOException {
            if (day < 0 || pending < 0 || pending > MAX_PENDING_BIRTHS) {
                throw new IOException("Invalid spatial demographic header");
            }
            data.writeLong(day);
            data.writeInt(pending);
        }

        void writeBirth(CitizenBirthEvent event) throws IOException {
            writeUuid(data, event.id());
            writeUuid(data, event.settlement());
            writeUuid(data, event.mother());
            writeUuid(data, event.father());
            data.writeLong(event.conceivedDay());
            data.writeLong(event.dueDay());
        }

        void finish() throws IOException {
            new DataOutputStream(output).writeInt((int) checksum.getValue());
        }
    }

    /** Reject missing, corrupt, duplicate or unsupported records rather than silently dropping residents. */
    public static Snapshot load(Path path) throws IOException {
        try (var reader = new Reader(path)) {
            var partitions = new ArrayList<Partition>(reader.partitionCount);
            while (reader.remainingPartitions > 0) partitions.add(reader.readPartition());
            reader.readDemography();
            var births = new ArrayList<CitizenBirthEvent>(reader.remainingBirths);
            while (reader.remainingBirths > 0) births.add(reader.readBirth());
            reader.finish();
            var snapshot = new Snapshot(reader.width, partitions, reader.day, births);
            validate(snapshot);
            return snapshot;
        }
    }

    /**
     * Single-pass, bounded record decoder shared by detached and transactional
     * readers. The caller must not publish staged state until finish succeeds.
     */
    static final class Reader implements AutoCloseable {
        private final java.io.InputStream input;
        private final CRC32C checksum = new CRC32C();
        private final DataInputStream data;
        final int width;
        final int partitionCount;
        int remainingPartitions;
        int remainingBirths;
        long day;

        Reader(Path path) throws IOException {
            input = new java.io.BufferedInputStream(Files.newInputStream(requireNonNull(path)));
            data = new DataInputStream(new CheckedInputStream(input, checksum));
            boolean opened = false;
            try {
                if (data.readInt() != MAGIC) throw new IOException("Unknown spatial citizen archive magic");
                if (data.readInt() != VERSION) {
                    throw new IOException("Unsupported spatial citizen archive version");
                }
                width = data.readInt();
                if (width <= 0) throw new IOException("Invalid spatial region width");
                partitionCount = data.readInt();
                if (partitionCount < 0 || partitionCount > MAX_PARTITIONS) {
                    throw new IOException("Invalid spatial partition count");
                }
                remainingPartitions = partitionCount;
                opened = true;
            } finally {
                if (!opened) input.close();
            }
        }

        Partition readPartition() throws IOException {
            Option<CitizenRegion> locality = switch (data.readUnsignedByte()) {
                case 0 -> none();
                case 1 -> {
                    String dimension = data.readUTF();
                    if (dimension.length() > MAX_DIMENSION_LENGTH) throw new IOException("Dimension identifier too long");
                    var id = NamespacedId.parse(dimension).ok().toOptional()
                            .orElseThrow(() -> new IOException("Invalid dimension identifier"));
                    yield some(new CitizenRegion(id, width, data.readInt(), data.readInt()));
                }
                default -> throw new IOException("Invalid spatial locality flag");
            };
            int length = data.readInt();
            if (length <= 0 || length > MAX_PARTITION_BYTES) throw new IOException("Invalid partition payload size");
            byte[] payload = data.readNBytes(length);
            if (payload.length != length) throw new IOException("Truncated citizen partition");
            var record = CitizenArchiveFile.readSnapshot(new ByteArrayInputStream(payload));
            if (record.day() != 0 || !record.births().isEmpty()) {
                throw new IOException("Demographic state is not supported in a spatial resident checkpoint");
            }
            remainingPartitions--;
            return new Partition(locality, record.citizens());
        }

        void readDemography() throws IOException {
            day = data.readLong();
            remainingBirths = data.readInt();
            if (day < 0) throw new IOException("Invalid demographic day");
            if (remainingBirths < 0 || remainingBirths > MAX_PENDING_BIRTHS) {
                throw new IOException("Invalid spatial birth count");
            }
        }

        CitizenBirthEvent readBirth() throws IOException {
            try {
                var event = new CitizenBirthEvent(readUuid(data), readUuid(data), readUuid(data),
                        readUuid(data), data.readLong(), data.readLong());
                remainingBirths--;
                return event;
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                throw new IOException("Invalid spatial birth event", invalid);
            }
        }

        void finish() throws IOException {
            long expected = checksum.getValue();
            if (new DataInputStream(input).readInt() != (int) expected) {
                throw new IOException("Spatial citizen archive checksum mismatch");
            }
            if (input.read() != -1) throw new IOException("Trailing spatial citizen archive data");
        }

        @Override
        public void close() throws IOException {
            input.close();
        }
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writeUuid(DataOutputStream data, UUID value) throws IOException {
        data.writeLong(value.getMostSignificantBits());
        data.writeLong(value.getLeastSignificantBits());
    }
}
