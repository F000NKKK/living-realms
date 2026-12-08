package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRecordCodec;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SampleArchiveCodecTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final NamespacedId BLOCK = new NamespacedId("test", "stone");
    private static final SampleBlockState STATE = new SampleBlockState(BLOCK, Map.of("b", "ß\u0000€😀", "a", "x"));
    private static final int MAGIC = 0x4c524b53;
    private static final int VERSION = 1;

    private static SpatialZone zone(int blocks, NamespacedId world) {
        return new SpatialZone(new UUID(1, 2), new UUID(3, 4), new ZoneDefinition(world, TYPE,
                new Cuboid(new BlockPoint(-1, 0, 0), new BlockPoint(blocks - 2, 0, 0))),
                new Revision(2), new Revision(1), new Revision(2));
    }

    private static BlockSample sample(SpatialZone source, List<SampleBlockState> palette, int[] indices,
            MemoryBudget budget) {
        return BlockSample.restore(source, palette, indices, indices.length, palette.size(), budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static byte[] encode(BlockSample sample) {
        return SampleArchiveCodec.encode(sample).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static byte[] footer(byte[] payload) {
        var crc = new CRC32C();
        crc.update(payload, 0, payload.length);
        return ByteBuffer.allocate(payload.length + Integer.BYTES).put(payload).putInt((int) crc.getValue()).array();
    }

    @FunctionalInterface
    private interface Payload {
        void write(DataOutputStream data) throws IOException;
    }

    private static byte[] raw(SpatialZone zone, int magic, int version, int paletteSize, Payload payload)
            throws IOException {
        var output = new ByteArrayOutputStream();
        var data = new DataOutputStream(output);
        data.writeInt(magic);
        data.writeInt(version);
        SpatialZoneRecordCodec.write(data, zone);
        data.writeInt(paletteSize);
        payload.write(data);
        return footer(output.toByteArray());
    }

    private static void writeState(DataOutputStream data, String id, int properties) throws IOException {
        data.writeUTF(id);
        data.writeInt(properties);
    }

    private static void rejected(byte[] bytes, SampleArchiveCodec.ArchiveError expected) {
        var budget = new MemoryBudget(64);
        assertTrue(SampleArchiveCodec.decode(bytes, budget).isErrAnd(expected::equals));
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().peakBytes());
    }

    @Test
    void roundTripPreservesProvenanceUnsignedPaletteIndicesAndCanonicalBytes() {
        var palette = new ArrayList<SampleBlockState>();
        palette.add(STATE);
        for (int i = 1; i < SampleArchiveCodec.MAX_PALETTE; i++) {
            palette.add(new SampleBlockState(BLOCK, Map.of("variant", Integer.toString(i))));
        }
        int[] indices = {255, 0, 128};
        var source = zone(indices.length, WORLD);
        var budget = new MemoryBudget(24);
        try (var original = sample(source, palette, indices, budget)) {
            var bytes = encode(original);
            assertEquals(bytes.length, SampleArchiveCodec.encodedSize(original).unwrapOrElse(error -> { throw new AssertionError(error); }));
            try (var restored = SampleArchiveCodec.decode(bytes, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(source, restored.source());
                assertEquals(palette, restored.palette());
                for (int i = 0; i < indices.length; i++) {
                    assertEquals(indices[i], restored.paletteIndexAt(i));
                    assertEquals(original.stateAt(i), restored.stateAt(i));
                }
                assertArrayEquals(bytes, encode(restored));
                assertEquals(24L, budget.reservedBytes());
            }
            assertEquals(12L, budget.reservedBytes());
            assertTrue(SampleArchiveCodec.decode(bytes, new MemoryBudget(11))
                    .isErrAnd(SampleArchiveCodec.ArchiveError.MEMORY_CAPACITY::equals));
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    @Test
    void rejectsEnvelopeAndBoundsBeforeReservation() throws IOException {
        var source = zone(1, WORLD);
        try (var original = sample(source, List.of(STATE), new int[]{0}, new MemoryBudget(4))) {
            var bytes = encode(original);
            rejected(null, SampleArchiveCodec.ArchiveError.LENGTH);
            rejected(new byte[11], SampleArchiveCodec.ArchiveError.LENGTH);
            rejected(new byte[SampleArchiveCodec.MAX_BYTES + 1], SampleArchiveCodec.ArchiveError.LENGTH);
            var damaged = bytes.clone();
            damaged[damaged.length - 1] ^= 1;
            rejected(damaged, SampleArchiveCodec.ArchiveError.CHECKSUM);
            rejected(raw(source, 0, VERSION, 1, data -> {}), SampleArchiveCodec.ArchiveError.MAGIC);
            rejected(raw(source, MAGIC, 2, 1, data -> {}), SampleArchiveCodec.ArchiveError.VERSION);
            rejected(raw(source, MAGIC, VERSION, 0, data -> {}), SampleArchiveCodec.ArchiveError.LIMIT);
            rejected(raw(source, MAGIC, VERSION, 257, data -> {}), SampleArchiveCodec.ArchiveError.LIMIT);
            rejected(raw(zone(4097, WORLD), MAGIC, VERSION, 1, data -> {}), SampleArchiveCodec.ArchiveError.LIMIT);
            rejected(footer(Arrays.copyOf(bytes, 8)), SampleArchiveCodec.ArchiveError.INVALID_DATA);
            assertThrows(NullPointerException.class, () -> SampleArchiveCodec.decode(bytes, null));
        }
    }

    @Test
    void rejectsInvalidPaletteMetadataCountsAndCellIndices() throws IOException {
        var source = zone(1, WORLD);
        for (String id : List.of("!", "test:" + "a".repeat(257))) {
            rejected(raw(source, MAGIC, VERSION, 1, data -> writeState(data, id, 0)),
                    SampleArchiveCodec.ArchiveError.INVALID_DATA);
        }
        for (int properties : new int[]{-1, SampleBlockState.MAX_PROPERTIES + 1}) {
            rejected(raw(source, MAGIC, VERSION, 1, data -> writeState(data, BLOCK.toString(), properties)),
                    SampleArchiveCodec.ArchiveError.INVALID_DATA);
        }
        rejected(raw(source, MAGIC, VERSION, 1, data -> {
            writeState(data, BLOCK.toString(), 2);
            data.writeUTF("a"); data.writeUTF("b"); data.writeUTF("a"); data.writeUTF("c");
        }), SampleArchiveCodec.ArchiveError.INVALID_DATA);
        rejected(raw(source, MAGIC, VERSION, 1, data -> {
            writeState(data, BLOCK.toString(), 1);
            data.writeUTF("a"); data.writeUTF("x".repeat(129));
        }), SampleArchiveCodec.ArchiveError.INVALID_DATA);
        rejected(raw(source, MAGIC, VERSION, 2, data -> {
            writeState(data, BLOCK.toString(), 0);
            writeState(data, BLOCK.toString(), 0);
            data.writeInt(1); data.writeByte(0);
        }), SampleArchiveCodec.ArchiveError.INVALID_DATA);
        for (int count : new int[]{0, 2}) {
            rejected(raw(source, MAGIC, VERSION, 1, data -> {
                writeState(data, BLOCK.toString(), 0);
                data.writeInt(count); data.writeByte(0);
            }), SampleArchiveCodec.ArchiveError.INVALID_DATA);
        }
        rejected(raw(source, MAGIC, VERSION, 1, data -> {
            writeState(data, BLOCK.toString(), 0);
            data.writeInt(1); data.writeByte(0); data.writeByte(0);
        }), SampleArchiveCodec.ArchiveError.INVALID_DATA);
        rejected(raw(source, MAGIC, VERSION, 1, data -> {
            writeState(data, BLOCK.toString(), 0);
            data.writeInt(1); data.writeByte(1);
        }), SampleArchiveCodec.ArchiveError.INVALID_DATA);
    }

    @Test
    void exactSizeRejectsInvalidLimitsAndBothProvenanceIdentifiers() {
        int count = SampleArchiveCodec.MAX_BLOCKS + 1;
        try (var large = sample(zone(count, WORLD), List.of(STATE), new int[count], new MemoryBudget(count * 4L))) {
            assertTrue(SampleArchiveCodec.encodedSize(large).isErrAnd(SampleArchiveCodec.ArchiveError.LIMIT::equals));
        }
        var palette = new ArrayList<SampleBlockState>();
        for (int i = 0; i <= SampleArchiveCodec.MAX_PALETTE; i++) {
            palette.add(new SampleBlockState(BLOCK, Map.of("variant", Integer.toString(i))));
        }
        try (var many = sample(zone(1, WORLD), palette, new int[]{0}, new MemoryBudget(4))) {
            assertTrue(SampleArchiveCodec.encodedSize(many).isErrAnd(SampleArchiveCodec.ArchiveError.LIMIT::equals));
        }
        var oversized = new NamespacedId("test", "x".repeat(256));
        var base = zone(1, WORLD);
        for (var source : List.of(zone(1, oversized), new SpatialZone(base.id(), base.owner(),
                new ZoneDefinition(WORLD, oversized, base.definition().bounds()), base.revision(),
                base.geometryRevision(), base.contentRevision()))) {
            try (var invalid = sample(source, List.of(STATE), new int[]{0}, new MemoryBudget(4))) {
                assertTrue(SampleArchiveCodec.encodedSize(invalid)
                        .isErrAnd(SampleArchiveCodec.ArchiveError.INVALID_DATA::equals));
            }
        }
        assertThrows(NullPointerException.class, () -> SampleArchiveCodec.encodedSize(null));
    }

    @Test
    void rejectsOversizeAndUnencodableProvenanceOnWrite() {
        assertThrows(NullPointerException.class, () -> SampleArchiveCodec.encode(null));
        int count = SampleArchiveCodec.MAX_BLOCKS + 1;
        try (var large = sample(zone(count, WORLD), List.of(STATE), new int[count], new MemoryBudget(count * 4L))) {
            assertTrue(SampleArchiveCodec.encode(large).isErrAnd(SampleArchiveCodec.ArchiveError.LIMIT::equals));
        }
        var palette = new ArrayList<SampleBlockState>();
        for (int i = 0; i <= SampleArchiveCodec.MAX_PALETTE; i++) {
            palette.add(new SampleBlockState(BLOCK, Map.of("variant", Integer.toString(i))));
        }
        try (var many = sample(zone(1, WORLD), palette, new int[]{0}, new MemoryBudget(4))) {
            assertTrue(SampleArchiveCodec.encode(many).isErrAnd(SampleArchiveCodec.ArchiveError.LIMIT::equals));
        }
        var longWorld = new NamespacedId("test", "x".repeat(256));
        var closed = sample(zone(1, longWorld), List.of(STATE), new int[]{0}, new MemoryBudget(4));
        try (closed) {
            assertTrue(SampleArchiveCodec.encode(closed)
                    .isErrAnd(SampleArchiveCodec.ArchiveError.INVALID_DATA::equals));
        }
        assertThrows(IllegalStateException.class, () -> SampleArchiveCodec.encode(closed));
    }
}
