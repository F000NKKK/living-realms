package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * locality while a migration is pending. This is not a demographic queue save.
 */
public final class CitizenSpatialArchive {
    private static final int MAGIC = 0x4c525350; // LRSP
    private static final int VERSION = 1;
    public static final int MAX_PARTITIONS = 4096;
    private static final int MAX_PARTITION_BYTES = 65536;
    private static final int MAX_DIMENSION_LENGTH = 256;

    public record Partition(Option<CitizenRegion> locality, List<CitizenPosition.State> citizens) {
        public Partition {
            requireNonNull(locality);
            citizens = List.copyOf(citizens);
        }
    }

    public record Snapshot(int blocksPerRegion, List<Partition> partitions) {
        public Snapshot {
            partitions = List.copyOf(partitions);
        }
    }

    private CitizenSpatialArchive() {}

    static void validate(Snapshot snapshot) throws IOException {
        requireNonNull(snapshot);
        if (snapshot.blocksPerRegion() <= 0) throw new IOException("Invalid spatial region width");
        if (snapshot.partitions().size() > MAX_PARTITIONS) throw new IOException("Too many citizen partitions");
        var ids = new HashSet<UUID>();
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
                if (identity.citizen() == null || identity.settlement() == null || !ids.add(identity.citizen())) {
                    throw new IOException("Invalid or duplicate global citizen identity");
                }
            }
        }
    }

    /** Validate before opening a temporary file; replace the whole generation atomically. */
    public static void save(Path path, Snapshot snapshot) throws IOException {
        requireNonNull(path);
        validate(snapshot);
        AtomicFile.replace(path, output -> {
            var checksum = new CRC32C();
            var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            data.writeInt(snapshot.blocksPerRegion());
            data.writeInt(snapshot.partitions().size());
            for (var partition : snapshot.partitions()) {
                if (partition.locality() instanceof Some<CitizenRegion>(var region)) {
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
            new DataOutputStream(output).writeInt((int) checksum.getValue());
        });
    }

    /** Reject missing, corrupt, duplicate or unsupported records rather than silently dropping residents. */
    public static Snapshot load(Path path) throws IOException {
        try (var input = Files.newInputStream(requireNonNull(path))) {
            var checksum = new CRC32C();
            var data = new DataInputStream(new CheckedInputStream(input, checksum));
            if (data.readInt() != MAGIC) throw new IOException("Unknown spatial citizen archive magic");
            if (data.readInt() != VERSION) throw new IOException("Unsupported spatial citizen archive version");
            int width = data.readInt();
            if (width <= 0) throw new IOException("Invalid spatial region width");
            int count = data.readInt();
            if (count < 0 || count > MAX_PARTITIONS) throw new IOException("Invalid spatial partition count");
            var partitions = new ArrayList<Partition>(count);
            for (int i = 0; i < count; i++) {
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
                partitions.add(new Partition(locality, record.citizens()));
            }
            if (new DataInputStream(input).readInt() != (int) checksum.getValue()) {
                throw new IOException("Spatial citizen archive checksum mismatch");
            }
            if (input.read() != -1) throw new IOException("Trailing spatial citizen archive data");
            var snapshot = new Snapshot(width, partitions);
            validate(snapshot);
            return snapshot;
        }
    }
}
