package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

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
            SpatialZoneRecordCodec.write(data, zone);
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
        var revision = SpatialZoneRecordCodec.readRevision(data);
        int count = data.readInt();
        checkCount(count);
        var zones = new ArrayList<SpatialZone>(count);
        for (int i = 0; i < count; i++) {
            zones.add(SpatialZoneRecordCodec.read(data));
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

}
