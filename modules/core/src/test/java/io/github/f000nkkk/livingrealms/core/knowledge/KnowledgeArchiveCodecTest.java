package io.github.f000nkkk.livingrealms.core.knowledge;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class KnowledgeArchiveCodecTest {

    private static final int MAGIC = 0x4c524b52;
    private static final int VERSION = 1;
    private static final int ENVELOPE_BYTES = 4 * Integer.BYTES;
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID FIRST = new UUID(Long.MIN_VALUE, 0);
    private static final UUID SECOND = new UUID(Long.MAX_VALUE, 0);
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());

    private static BlockSample sample(UUID id, long revision, NamespacedId world, MemoryBudget budget) {
        var zone = new SpatialZone(id, OWNER, new ZoneDefinition(world, TYPE,
                new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(0, 0, 0))),
                new Revision(revision), new Revision(1), new Revision(revision));
        return BlockSample.restore(zone, List.of(STONE), new int[]{0}, 1, 1, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static byte[] encode(SampleRepository repository) {
        return KnowledgeArchiveCodec.encode(repository).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static byte[] frame(UUID id, long revision) {
        try (var sample = sample(id, revision, WORLD, new MemoryBudget(4))) {
            return SampleArchiveCodec.encode(sample).unwrapOrElse(error -> { throw new AssertionError(error); });
        }
    }

    private static byte[] raw(int magic, int version, int count, byte[] payload) {
        var data = ByteBuffer.allocate(ENVELOPE_BYTES + payload.length);
        data.putInt(magic).putInt(version).putInt(count).put(payload);
        var checksum = new CRC32C();
        checksum.update(data.array(), 0, data.position());
        data.putInt((int) checksum.getValue());
        return data.array();
    }

    private static byte[] frames(byte[]... frames) {
        int bytes = Arrays.stream(frames).mapToInt(frame -> Integer.BYTES + frame.length).sum();
        var data = ByteBuffer.allocate(bytes);
        for (var frame : frames) {
            data.putInt(frame.length).put(frame);
        }
        return data.array();
    }

    private static void rejected(byte[] bytes, KnowledgeArchiveCodec.ArchiveError expected, MemoryBudget budget) {
        long before = budget.reservedBytes();
        long reservations = budget.snapshot().activeReservations();
        assertTrue(KnowledgeArchiveCodec.decode(bytes, budget).isErrAnd(expected::equals));
        assertEquals(before, budget.reservedBytes());
        assertEquals(reservations, budget.snapshot().activeReservations());
    }

    @Test
    void deterministicArchiveAndIndependentRestorePreserveOwnership() {
        var budget = new MemoryBudget(32);
        try (var left = new SampleRepository(2); var right = new SampleRepository(2)) {
            assertTrue(left.store(sample(SECOND, 2, WORLD, budget)).isOk());
            assertTrue(left.store(sample(FIRST, 1, WORLD, budget)).isOk());
            assertTrue(right.store(sample(FIRST, 1, WORLD, budget)).isOk());
            assertTrue(right.store(sample(SECOND, 2, WORLD, budget)).isOk());
            byte[] bytes = encode(left);
            assertArrayEquals(bytes, encode(right));
            assertArrayEquals(raw(MAGIC, VERSION, 2, frames(frame(FIRST, 1), frame(SECOND, 2))), bytes);
            try (var restored = KnowledgeArchiveCodec.decode(bytes, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertTrue(restored.stateAt(FIRST, 0).isSomeAnd(STONE::equals));
                assertTrue(restored.stateAt(SECOND, 0).isSomeAnd(STONE::equals));
                assertArrayEquals(bytes, encode(restored));
                assertEquals(24L, budget.reservedBytes());
            }
            assertEquals(16L, budget.reservedBytes());
            assertTrue(KnowledgeArchiveCodec.encode(left, bytes.length).isOk());
            assertTrue(KnowledgeArchiveCodec.encode(left, bytes.length - 1)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
        }
        assertEquals(0L, budget.reservedBytes());
        try (var empty = new SampleRepository(1)) {
            byte[] bytes = encode(empty);
            assertArrayEquals(raw(MAGIC, VERSION, 0, new byte[0]), bytes);
            try (var restored = KnowledgeArchiveCodec.decode(bytes, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertArrayEquals(bytes, encode(restored));
            }
        }
    }

    @Test
    void rejectsMalformedEnvelopeAndFrameLengths() {
        var budget = new MemoryBudget(8);
        var empty = new byte[0];
        rejected(null, KnowledgeArchiveCodec.ArchiveError.LENGTH, budget);
        rejected(new byte[15], KnowledgeArchiveCodec.ArchiveError.LENGTH, budget);
        rejected(new byte[KnowledgeArchiveCodec.MAX_BYTES + 1], KnowledgeArchiveCodec.ArchiveError.LENGTH, budget);
        var damaged = raw(MAGIC, VERSION, 0, empty);
        damaged[damaged.length - 1] ^= 1;
        rejected(damaged, KnowledgeArchiveCodec.ArchiveError.CHECKSUM, budget);
        rejected(raw(0, VERSION, 0, empty), KnowledgeArchiveCodec.ArchiveError.MAGIC, budget);
        rejected(raw(MAGIC, 2, 0, empty), KnowledgeArchiveCodec.ArchiveError.VERSION, budget);
        for (int count : new int[]{-1, KnowledgeArchiveCodec.MAX_SAMPLES + 1}) {
            rejected(raw(MAGIC, VERSION, count, empty), KnowledgeArchiveCodec.ArchiveError.LIMIT, budget);
        }
        rejected(raw(MAGIC, VERSION, 1, empty), KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME, budget);
        for (int length : new int[]{-1, 0, SampleArchiveCodec.MAX_BYTES + 1, 1}) {
            rejected(raw(MAGIC, VERSION, 1, ByteBuffer.allocate(4).putInt(length).array()),
                    KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME, budget);
        }
        rejected(raw(MAGIC, VERSION, 0, new byte[]{1}), KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME, budget);
        assertThrows(NullPointerException.class, () -> KnowledgeArchiveCodec.decode(empty, null));
    }

    @Test
    void lateFailuresAndDuplicateRevisionsRollBackAllStagedSamples() {
        byte[] first = frame(FIRST, 1);
        byte[] second = frame(SECOND, 2);
        var budget = new MemoryBudget(12);
        // Keep a reservation from another repository while restoration fails.
        try (var existing = new SampleRepository(1)) {
            assertTrue(existing.store(sample(SECOND, 3, WORLD, budget)).isOk());
            var invalid = second.clone();
            invalid[invalid.length - 1] ^= 1;
            rejected(raw(MAGIC, VERSION, 2, frames(first, invalid)),
                    KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME, budget);
            for (long revision : new long[]{1, 2}) {
                rejected(raw(MAGIC, VERSION, 2, frames(first, frame(FIRST, revision))),
                        KnowledgeArchiveCodec.ArchiveError.DUPLICATE_ID, budget);
            }
            rejected(raw(MAGIC, VERSION, 1, frames(first, second)),
                    KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME, budget);
            assertTrue(existing.stateAt(SECOND, 0).isSomeAnd(STONE::equals));
        }
        assertEquals(0L, budget.reservedBytes());
        var tight = new MemoryBudget(4);
        rejected(raw(MAGIC, VERSION, 2, frames(first, second)),
                KnowledgeArchiveCodec.ArchiveError.MEMORY_CAPACITY, tight);
        assertEquals(4L, tight.snapshot().peakBytes());
    }

    @Test
    void restoredFrameCapacityRefusalClosesUntransferredSample() {
        var budget = new MemoryBudget(4);
        try (var repository = SampleRepository.persistent(ENVELOPE_BYTES)) {
            var rejected = sample(FIRST, 1, WORLD, budget);
            assertTrue(KnowledgeArchiveCodec.insert(repository, rejected)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
            assertEquals(0L, budget.reservedBytes());
            assertEquals(0L, budget.snapshot().activeReservations());
            assertTrue(repository.provenance().isEmpty());
        }
    }

    @Test
    void persistentAdmissionAccountsForReplacementRemovalAndExactFrameLimit() {
        var budget = new MemoryBudget(16);
        int limit = ENVELOPE_BYTES + Integer.BYTES + frame(FIRST, 1).length;
        assertThrows(IllegalArgumentException.class, () -> SampleRepository.persistent(ENVELOPE_BYTES - 1));
        assertThrows(IllegalArgumentException.class, () -> SampleRepository.persistent(KnowledgeArchiveCodec.MAX_BYTES + 1));
        try (var repository = SampleRepository.persistent(limit)) {
            assertTrue(repository.store(sample(FIRST, 1, WORLD, budget)).isOk());
            assertEquals(limit, encode(repository).length);
            try (var extra = sample(SECOND, 2, WORLD, budget)) {
                assertTrue(repository.store(extra).isErrAnd(SampleRepository.StoreError.CAPACITY::equals));
                assertEquals(STONE, extra.stateAt(0));
            }
            var largerWorld = new NamespacedId("test", "longer_world");
            try (var larger = sample(FIRST, 2, largerWorld, budget)) {
                assertTrue(repository.store(larger).isErrAnd(SampleRepository.StoreError.CAPACITY::equals));
            }
            try (var invalid = sample(FIRST, 2, new NamespacedId("test", "x".repeat(256)), budget)) {
                assertTrue(repository.store(invalid).isErrAnd(SampleRepository.StoreError.CAPACITY::equals));
            }
            assertEquals(4L, budget.reservedBytes());
            assertArrayEquals(raw(MAGIC, VERSION, 1, frames(frame(FIRST, 1))), encode(repository));
            assertTrue(repository.store(sample(FIRST, 2, WORLD, budget)).isOk());
            assertEquals(limit, encode(repository).length);
            assertEquals(4L, budget.reservedBytes());
            assertTrue(repository.remove(FIRST));
            assertEquals(0L, budget.reservedBytes());
            assertTrue(repository.store(sample(SECOND, 3, WORLD, budget)).isOk());
            assertEquals(limit, encode(repository).length);
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    @Test
    void encoderRefusesLimitsAndInvalidNestedFramesWithoutMutatingRepository() {
        assertThrows(NullPointerException.class, () -> KnowledgeArchiveCodec.encode(null));
        var budget = new MemoryBudget((KnowledgeArchiveCodec.MAX_SAMPLES + 1L) * 4);
        try (var repository = new SampleRepository(KnowledgeArchiveCodec.MAX_SAMPLES + 1)) {
            assertThrows(IllegalArgumentException.class, () -> KnowledgeArchiveCodec.encode(repository, 15));
            assertThrows(IllegalArgumentException.class, () -> KnowledgeArchiveCodec.encode(repository,
                    KnowledgeArchiveCodec.MAX_BYTES + 1));
            for (int i = 0; i <= KnowledgeArchiveCodec.MAX_SAMPLES; i++) {
                assertTrue(repository.store(sample(new UUID(0, i), 1, WORLD, budget)).isOk());
            }
            assertTrue(KnowledgeArchiveCodec.encode(repository).isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
        }
        assertEquals(0L, budget.reservedBytes());
        try (var repository = new SampleRepository(1)) {
            assertTrue(repository.store(sample(FIRST, 1, new NamespacedId("test", "x".repeat(256)), budget)).isOk());
            assertTrue(KnowledgeArchiveCodec.encodedSize(repository)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME::equals));
            assertTrue(KnowledgeArchiveCodec.encode(repository)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME::equals));
            assertTrue(repository.stateAt(FIRST, 0).isSomeAnd(STONE::equals));
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void fullSampleCountRoundTripsAtTheExactArchiveByteCeiling() {
        int count = KnowledgeArchiveCodec.MAX_SAMPLES;
        var budget = new MemoryBudget(2L * count * Integer.BYTES);
        try (var source = new SampleRepository(count + 1)) {
            for (int i = 0; i < count; i++) {
                assertTrue(source.store(sample(new UUID(0, i), 1, WORLD, budget)).isOk());
            }
            int measured = KnowledgeArchiveCodec.encodedSize(source)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var bytes = KnowledgeArchiveCodec.encode(source, measured)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(measured, bytes.length);
            assertEquals(count, ByteBuffer.wrap(bytes).getInt(2 * Integer.BYTES));
            assertTrue(KnowledgeArchiveCodec.encode(source, measured - 1)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
            try (var restored = KnowledgeArchiveCodec.decode(bytes, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertArrayEquals(bytes, encode(restored));
                assertTrue(restored.stateAt(new UUID(0, count - 1), 0).isSomeAnd(STONE::equals));
                assertEquals(2L * count * Integer.BYTES, budget.reservedBytes());
            }
            assertEquals((long) count * Integer.BYTES, budget.reservedBytes());
            assertTrue(source.store(sample(new UUID(0, count), 1, WORLD, budget)).isOk());
            assertTrue(KnowledgeArchiveCodec.encodedSize(source)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
            assertTrue(KnowledgeArchiveCodec.encode(source)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
            assertTrue(source.stateAt(new UUID(0, count), 0).isSomeAnd(STONE::equals));
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void emptyRepositoryFitsTheMinimumEnvelopeAndTheMaximumLengthReachesChecksumValidation() {
        var budget = new MemoryBudget(0);
        try (var empty = new SampleRepository(1)) {
            var bytes = KnowledgeArchiveCodec.encode(empty, KnowledgeArchiveCodec.MIN_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertArrayEquals(raw(MAGIC, VERSION, 0, new byte[0]), bytes);
            assertEquals(KnowledgeArchiveCodec.MIN_BYTES, bytes.length);
            try (var restored = KnowledgeArchiveCodec.decode(bytes, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertTrue(restored.provenance().isEmpty());
            }
        }
        // A file exactly at the global ceiling is admitted to envelope validation.
        // Its deliberately incorrect checksum prevents frame parsing or reservations.
        byte[] atLimit = new byte[KnowledgeArchiveCodec.MAX_BYTES];
        int footer = atLimit.length - Integer.BYTES;
        var checksum = new CRC32C();
        checksum.update(atLimit, 0, footer);
        ByteBuffer.wrap(atLimit).putInt(footer, (int) checksum.getValue() ^ 1);
        rejected(atLimit, KnowledgeArchiveCodec.ArchiveError.CHECKSUM, budget);
    }
}
