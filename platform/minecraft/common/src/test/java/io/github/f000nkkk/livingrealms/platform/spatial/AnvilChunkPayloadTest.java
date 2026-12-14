package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class AnvilChunkPayloadTest {
    private static final int SECTOR = 4096;
    @TempDir Path directory;

    private static byte[] compress(int codec, byte[] payload) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var stream = codec == 1 ? new GZIPOutputStream(bytes) : new DeflaterOutputStream(bytes)) {
            stream.write(payload);
        }
        return bytes.toByteArray();
    }

    private Path region(int x, int z, int codec, byte[] payload) throws IOException {
        int count = (payload.length + 5 + SECTOR - 1) / SECTOR;
        var data = ByteBuffer.allocate((count + 2) * SECTOR);
        int entry = Math.floorMod(x, 32) + 32 * Math.floorMod(z, 32);
        data.putInt(entry * Integer.BYTES, (2 << 8) | count);
        data.position(2 * SECTOR);
        data.putInt(payload.length + 1).put((byte) codec).put(payload);
        return Files.write(directory.resolve("r." + Math.floorDiv(x, 32) + "."
                + Math.floorDiv(z, 32) + ".mca"), data.array());
    }

    @Test
    void readsAllSupportedCompressionModesAtNegativeRegionBoundariesWithoutChangingFiles() throws IOException {
        byte[] payload = {10, 0, 0, 1, 0, 1, 120, 42, 0};
        for (int codec = 1; codec <= 3; codec++) {
            var path = region(-1, -33, codec, codec == 3 ? payload : compress(codec, payload));
            assertEquals("r.-1.-2.mca", path.getFileName().toString());
            var original = Files.readAllBytes(path);
            assertArrayEquals(payload, AnvilChunkPayload.read(directory, -1, -33));
            var returned = AnvilChunkPayload.read(directory, -1, -33);
            returned[0] = 0;
            assertArrayEquals(payload, AnvilChunkPayload.read(directory, -1, -33));
            assertArrayEquals(original, Files.readAllBytes(path));
            assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, -2, -33));
        }
    }

    @Test
    void acceptsCompleteFinalPayloadWithoutPaddingButRejectsTruncation() throws IOException {
        var payload = new byte[SECTOR + 37];
        payload[0] = 10;
        payload[payload.length - 1] = 42;
        var path = region(0, 0, 3, payload);
        var original = Files.readAllBytes(path);
        var liveSave = java.util.Arrays.copyOf(original, 2 * SECTOR + 5 + payload.length);
        Files.write(path, liveSave);
        assertArrayEquals(payload, AnvilChunkPayload.read(directory, 0, 0));
        assertArrayEquals(liveSave, Files.readAllBytes(path));
        Files.write(path, java.util.Arrays.copyOf(liveSave, liveSave.length - 1));
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        var falseAllocation = ByteBuffer.wrap(liveSave);
        falseAllocation.putInt(0, (2 << 8) | 3);
        Files.write(path, falseAllocation.array());
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
    }

    @Test
    void rejectsMissingTruncatedAndInvalidRegionLocations() throws IOException {
        assertThrows(NullPointerException.class, () -> AnvilChunkPayload.read(null, 0, 0));
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        var path = directory.resolve("r.0.0.mca");
        assertFalse(Files.exists(path));
        Files.write(path, new byte[SECTOR]);
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        Files.write(path, new byte[2 * SECTOR + 1]);
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        // Location is valid in sector units, but the live file ends before the
        // four-byte length and one-byte compression header can be read.
        var shortHeader = ByteBuffer.allocate(2 * SECTOR + 4);
        shortHeader.putInt(0, (2 << 8) | 1);
        shortHeader.putInt(2 * SECTOR, 2);
        Files.write(path, shortHeader.array());
        var failure = assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        assertEquals("Missing or invalid Anvil chunk location", failure.getMessage());
        for (int location : new int[]{(1 << 8) | 1, 2 << 8, (3 << 8) | 1, (2 << 8) | 2}) {
            var bytes = ByteBuffer.allocate(3 * SECTOR);
            bytes.putInt(0, location);
            Files.write(path, bytes.array());
            assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        }
    }

    @Test
    void rejectsInvalidLengthsUnsupportedCodecsAndDamagedCompressedData() throws IOException {
        var path = region(0, 0, 3, new byte[]{10});
        for (int length : new int[]{0, 1, -1, SECTOR - 3}) {
            var bytes = ByteBuffer.wrap(Files.readAllBytes(path));
            bytes.putInt(2 * SECTOR, length);
            Files.write(path, bytes.array());
            assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        }
        for (int codec : new int[]{0, 4, 128 | 2, 255}) {
            region(0, 0, codec, new byte[]{10});
            assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        }
        for (int codec : new int[]{1, 2}) {
            region(0, 0, codec, new byte[]{1, 2, 3, 4});
            assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        }
    }

    @Test
    void capsInflationAndRejectsEmptyDecodedPayload() throws IOException {
        region(0, 0, 2, compress(2, new byte[0]));
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
        var limit = new byte[AnvilChunkPayload.MAX_UNCOMPRESSED_BYTES];
        region(0, 0, 2, compress(2, limit));
        assertEquals(limit.length, AnvilChunkPayload.read(directory, 0, 0).length);
        region(0, 0, 2, compress(2, new byte[limit.length + 1]));
        assertThrows(IOException.class, () -> AnvilChunkPayload.read(directory, 0, 0));
    }
}
