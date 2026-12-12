package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

import static java.util.Objects.requireNonNull;

/**
 * Cold, read-only Anvil region payload reader for a trusted, quiescent
 * dimension directory. The caller must independently establish that native
 * writes have completed and remain excluded while reading. A successful read
 * is not a flush, durability acknowledgement, or validated chunk NBT.
 * External and unfamiliar compression formats are deliberately refused.
 */
public final class AnvilChunkPayload {
    private static final int CHUNKS_PER_REGION = 32;
    private static final int SECTOR_BYTES = 4096;
    private static final int HEADER_BYTES = 2 * SECTOR_BYTES;
    public static final int MAX_UNCOMPRESSED_BYTES = 8 * 1024 * 1024;

    private AnvilChunkPayload() {}

    /**
     * Read only the addressed chunk's bounded uncompressed payload. No region
     * creation, timestamp changes, native chunk load, or unbounded inflate.
     * The returned byte array belongs exclusively to the caller.
     */
    public static byte[] read(Path regionDirectory, int chunkX, int chunkZ) throws IOException {
        var path = regionFile(regionDirectory, chunkX, chunkZ);
        int entry = Math.floorMod(chunkX, CHUNKS_PER_REGION)
                + CHUNKS_PER_REGION * Math.floorMod(chunkZ, CHUNKS_PER_REGION);
        try (var file = new RandomAccessFile(path.toFile(), "r")) {
            long size = file.length();
            if (size < HEADER_BYTES) {
                throw new IOException("Invalid Anvil region length");
            }
            file.seek((long) entry * Integer.BYTES);
            int location = file.readInt();
            int sector = location >>> 8;
            int count = location & 0xff;
            long offset = (long) sector * SECTOR_BYTES;
            int capacity = count * SECTOR_BYTES;
            // Vanilla may leave the final sector unpadded after a flushed live
            // save. Check the allocation separately from the actual byte span.
            long availableSectors = (size - 1) / SECTOR_BYTES + 1;
            if (sector < 2 || count == 0 || (long) sector + count > availableSectors
                    || size - offset < Integer.BYTES + 1) {
                throw new IOException("Missing or invalid Anvil chunk location");
            }
            file.seek(offset);
            int length = file.readInt();
            if (length <= 1 || length > capacity - Integer.BYTES || length > size - offset - Integer.BYTES) {
                throw new IOException("Invalid Anvil chunk length");
            }
            int compression = file.readUnsignedByte();
            // The high bit denotes an external .mcc payload. Reject before
            // allocating or looking up any other file.
            if (compression < 1 || compression > 3) {
                throw new IOException("Unsupported Anvil chunk compression: " + compression);
            }
            byte[] compressed = new byte[length - 1];
            file.readFully(compressed);
            return inflate(compression, compressed);
        }
    }

    /** Region backing the inline payload; does not open or create it. */
    public static Path regionFile(Path regionDirectory, int chunkX, int chunkZ) {
        return requireNonNull(regionDirectory).resolve("r."
                + Math.floorDiv(chunkX, CHUNKS_PER_REGION) + "."
                + Math.floorDiv(chunkZ, CHUNKS_PER_REGION) + ".mca");
    }

    private static byte[] inflate(int compression, byte[] compressed) throws IOException {
        var bytes = new ByteArrayInputStream(compressed);
        try (InputStream decoded = switch (compression) {
            case 1 -> new GZIPInputStream(bytes);
            case 2 -> new InflaterInputStream(bytes);
            // read() has validated that the only remaining codec is raw.
            default -> bytes;
        }) {
            var payload = decoded.readNBytes(MAX_UNCOMPRESSED_BYTES + 1);
            if (payload.length == 0 || payload.length > MAX_UNCOMPRESSED_BYTES) {
                throw new IOException("Invalid or oversized Anvil payload");
            }
            return payload;
        }
    }
}
