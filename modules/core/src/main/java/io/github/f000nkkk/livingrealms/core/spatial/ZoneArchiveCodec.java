package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.UUID;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

/**
 * Versioned big-endian archive with CRC32C footer. Streams remain caller-owned.
 * Bounds limit record count and identifiers, not the physical size of a world.
 * CRC detects accidental corruption, not hostile tampering.
 */
public final class ZoneArchiveCodec {

    private static final int MAGIC = 0x4c525a4e; // LRZN
    private static final int VERSION = 1;
    public static final int MAX_RECORDS = 100_000;
    private static final int MAX_IDENTIFIER_LENGTH = 255;

    private ZoneArchiveCodec() {}

    public static void write(OutputStream output, ZoneArchive archive) throws IOException {
        checkCount(archive.zones().size());
        var checksum = new CRC32C();
        var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
        data.writeInt(MAGIC);
        data.writeInt(VERSION);
        data.writeLong(archive.revision().value());
        data.writeInt(archive.zones().size());
        for (var zone : archive.zones()) {
            writeUuid(data, zone.id());
            writeUuid(data, zone.owner());
            writeId(data, zone.definition().dimension());
            writeId(data, zone.definition().type());
            writePoint(data, zone.definition().bounds().min());
            writePoint(data, zone.definition().bounds().max());
            data.writeLong(zone.revision().value());
            data.writeLong(zone.geometryRevision().value());
            data.writeLong(zone.contentRevision().value());
        }
        new DataOutputStream(output).writeInt((int) checksum.getValue());
    }

    public static ZoneArchive read(InputStream input) throws IOException {
        var checksum = new CRC32C();
        var data = new DataInputStream(new CheckedInputStream(input, checksum));
        if (data.readInt() != MAGIC) {
            throw new IOException("Unknown zone archive magic");
        }
        if (data.readInt() != VERSION) {
            throw new IOException("Unsupported zone archive version");
        }
        var revision = readRevision(data);
        int count = data.readInt();
        checkCount(count);
        var zones = new ArrayList<SpatialZone>(count);
        for (int i = 0; i < count; i++) {
            var id = readUuid(data);
            var owner = readUuid(data);
            var dimension = readId(data);
            var type = readId(data);
            Cuboid bounds;
            try {
                bounds = new Cuboid(readPoint(data), readPoint(data));
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Invalid zone bounds", invalid);
            }
            zones.add(new SpatialZone(id, owner, new ZoneDefinition(dimension, type, bounds),
                    readRevision(data), readRevision(data), readRevision(data)));
        }
        int expected = new DataInputStream(input).readInt();
        if (expected != (int) checksum.getValue()) {
            throw new IOException("Zone archive checksum mismatch");
        }
        if (input.read() != -1) {
            throw new IOException("Trailing zone archive data");
        }
        return new ZoneArchive(revision, zones);
    }

    private static void checkCount(int count) throws IOException {
        if (count < 0 || count > MAX_RECORDS) {
            throw new IOException("Invalid zone archive record count");
        }
    }

    private static Revision readRevision(DataInputStream data) throws IOException {
        long value = data.readLong();
        if (value < 0) {
            throw new IOException("Negative archive revision");
        }
        return new Revision(value);
    }

    private static void writeId(DataOutputStream data, NamespacedId id) throws IOException {
        String value = id.toString();
        if (value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IOException("Zone identifier exceeds archive limit");
        }
        data.writeUTF(value);
    }

    private static NamespacedId readId(DataInputStream data) throws IOException {
        String value = data.readUTF();
        if (value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IOException("Zone identifier exceeds archive limit");
        }
        var parsed = NamespacedId.parse(value);
        if (parsed.ok() instanceof io.github.f000nkkk.livingrealms.foundation.types.Some<NamespacedId>(var id)) {
            return id;
        }
        throw new IOException("Invalid zone identifier");
    }

    private static void writeUuid(DataOutputStream data, UUID id) throws IOException {
        data.writeLong(id.getMostSignificantBits());
        data.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writePoint(DataOutputStream data, BlockPoint point) throws IOException {
        data.writeInt(point.x());
        data.writeInt(point.y());
        data.writeInt(point.z());
    }

    private static BlockPoint readPoint(DataInputStream data) throws IOException {
        return new BlockPoint(data.readInt(), data.readInt(), data.readInt());
    }
}
