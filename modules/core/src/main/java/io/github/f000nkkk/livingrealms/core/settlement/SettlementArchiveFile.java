package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRecordCodec;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveCodec;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Current-only settlement archive; territory and marker are replaced atomically together. */
public final class SettlementArchiveFile {

    private static final int MAGIC = 0x4c525354; // LRST
    private static final int VERSION_WITHOUT_NAMES = 1;
    private static final int VERSION = 2;
    // Modified UTF-8 uses at most three bytes per UTF-16 code unit.
    private static final int MAX_NAME_BYTES = 3 * SettlementNames.MAX_LENGTH; // below 256, high length byte remains zero

    private SettlementArchiveFile() {}

    public static Result<SettlementRegistry, ZoneMutationError> open(Path path,
            Map<NamespacedId, Cuboid> dimensions, int capacity, MemoryBudget budget) throws IOException {
        requireNonNull(path);
        SettlementArchive archive;
        try {
            archive = load(path);
        } catch (NoSuchFileException missing) {
            return SettlementRegistry.create(dimensions, capacity, budget);
        }
        return SettlementRegistry.restore(archive, dimensions, capacity, budget);
    }

    public static SettlementArchive load(Path path) throws IOException {
        try (var input = Files.newInputStream(requireNonNull(path))) {
            var checksum = new CRC32C();
            var data = new DataInputStream(new CheckedInputStream(input, checksum));
            if (data.readInt() != MAGIC) {
                throw new IOException("Unknown settlement archive magic");
            }
            int version = data.readInt();
            if (version != VERSION && version != VERSION_WITHOUT_NAMES) {
                throw new IOException("Unsupported settlement archive version");
            }
            long revision = data.readLong();
            if (revision < 0) {
                throw new IOException("Negative settlement archive revision");
            }
            int count = data.readInt();
            checkCount(count);
            var entries = new ArrayList<SettlementArchive.Entry>(count);
            for (int index = 0; index < count; index++) {
                var zone = SpatialZoneRecordCodec.read(data);
                var anchor = new BlockPoint(data.readInt(), data.readInt(), data.readInt());
                var names = version == VERSION_WITHOUT_NAMES ? SettlementNames.EMPTY
                        : new SettlementNames(readName(data), readName(data));
                if (!names.validStored()) {
                    throw new IOException("Invalid settlement display names");
                }
                entries.add(new SettlementArchive.Entry(zone, anchor, names));
            }
            if (new DataInputStream(input).readInt() != (int) checksum.getValue()) {
                throw new IOException("Settlement archive checksum mismatch");
            }
            if (input.read() != -1) {
                throw new IOException("Trailing settlement archive data");
            }
            return new SettlementArchive(new Revision(revision), entries);
        }
    }

    public static void save(Path path, SettlementArchive archive) throws IOException {
        requireNonNull(path);
        requireNonNull(archive);
        checkCount(archive.entries().size());
        AtomicFile.replace(path, output -> {
            var checksum = new CRC32C();
            var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            data.writeLong(archive.revision().value());
            data.writeInt(archive.entries().size());
            for (var entry : archive.entries()) {
                SpatialZoneRecordCodec.write(data, entry.zone());
                data.writeInt(entry.anchor().x());
                data.writeInt(entry.anchor().y());
                data.writeInt(entry.anchor().z());
                if (!entry.names().validStored()) {
                    throw new IOException("Invalid settlement display names");
                }
                data.writeUTF(entry.names().settlement());
                data.writeUTF(entry.names().polity());
            }
            new DataOutputStream(output).writeInt((int) checksum.getValue());
        });
    }

    /** Reject an oversized length prefix before allocating its payload; preserve the v2 modified UTF encoding. */
    private static String readName(DataInputStream data) throws IOException {
        int length = data.readUnsignedShort();
        if (length > MAX_NAME_BYTES) {
            throw new IOException("Settlement display name exceeds encoded byte limit");
        }
        var encoded = new byte[Short.BYTES + length];
        encoded[1] = (byte) length;
        data.readFully(encoded, Short.BYTES, length);
        return new DataInputStream(new ByteArrayInputStream(encoded)).readUTF();
    }

    private static void checkCount(int count) throws IOException {
        if (count < 0 || count > ZoneArchiveCodec.MAX_RECORDS) {
            throw new IOException("Invalid settlement archive record count");
        }
    }
}
