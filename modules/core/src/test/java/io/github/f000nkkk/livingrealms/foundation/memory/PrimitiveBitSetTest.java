package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class PrimitiveBitSetTest {

    private static final int CAPACITY = 256;
    private static final int SIZE = 130;

    private static PrimitiveBitSet mask(ArenaStorage arena, int size) {
        return PrimitiveBitSet.allocate(arena, size).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void bitOperationsAndTailBitsMatchFixedCapacity() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CAPACITY);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            var bits = mask(arena, SIZE);
            assertEquals(SIZE, bits.size());
            assertEquals(24, bits.byteSize());
            assertEquals(0, bits.cardinality());
            assertEquals(PrimitiveBitSet.NO_BIT, bits.nextSetBit(0));
            for (int index : new int[]{0, 63, 64, 129}) {
                bits.set(index);
                assertTrue(bits.get(index));
            }
            assertFalse(bits.get(1));
            assertEquals(4, bits.cardinality());
            assertEquals(0, bits.nextSetBit(0));
            assertEquals(63, bits.nextSetBit(1));
            assertEquals(64, bits.nextSetBit(64));
            assertEquals(129, bits.nextSetBit(65));
            assertEquals(PrimitiveBitSet.NO_BIT, bits.nextSetBit(SIZE));
            bits.clear(63);
            bits.flip(64);
            bits.flip(65);
            assertFalse(bits.get(63));
            assertFalse(bits.get(64));
            assertTrue(bits.get(65));
            assertEquals(3, bits.cardinality());
            bits.setAll();
            assertEquals(SIZE, bits.cardinality());
            for (int i = 0; i < SIZE; i++) {
                assertTrue(bits.get(i));
            }
            bits.clearAll();
            assertEquals(0, bits.cardinality());
            assertEquals(PrimitiveBitSet.NO_BIT, bits.nextSetBit(129));
            var aligned = mask(arena, Long.SIZE);
            aligned.setAll();
            assertEquals(Long.SIZE, aligned.cardinality());
            assertEquals(PrimitiveBitSet.NO_BIT, aligned.nextSetBit(Long.SIZE));
            var single = mask(arena, 1);
            single.setAll();
            assertEquals(1, single.cardinality());
            assertThrows(IndexOutOfBoundsException.class, () -> bits.get(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> bits.set(SIZE));
            assertThrows(IndexOutOfBoundsException.class, () -> bits.clear(SIZE));
            assertThrows(IndexOutOfBoundsException.class, () -> bits.flip(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> bits.nextSetBit(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> bits.nextSetBit(SIZE + 1));
            assertEquals(CAPACITY, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> bits.get(0));
            assertThrows(IllegalStateException.class, () -> bits.nextSetBit(SIZE));
        }
    }

    @Test
    void wordwiseOperationsAndCompatibilityChecks() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            var a = mask(arena, SIZE);
            var b = mask(arena, SIZE);
            var other = mask(arena, 64);
            a.set(1);
            a.set(129);
            b.set(64);
            assertFalse(a.intersects(b));
            b.set(129);
            assertTrue(a.intersects(b));
            a.or(b);
            assertEquals(3, a.cardinality());
            assertTrue(a.get(1));
            assertTrue(a.get(64));
            assertTrue(a.get(129));
            a.and(b);
            assertEquals(2, a.cardinality());
            assertFalse(a.get(1));
            a.flip(1);
            a.xor(b);
            assertEquals(1, a.cardinality());
            assertTrue(a.get(1));
            a.or(b);
            a.andNot(b);
            assertEquals(1, a.cardinality());
            assertTrue(a.get(1));
            assertEquals(2, b.cardinality());
            a.xor(a);
            assertEquals(0, a.cardinality());
            assertThrows(IllegalArgumentException.class, () -> a.and(other));
            assertThrows(NullPointerException.class, () -> a.or(null));
        }
    }

    @Test
    void everyWordOperationRejectsDifferentLogicalSizesBeforeMutation() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            var a = mask(arena, 63);
            var b = mask(arena, 64);
            a.set(1);
            b.set(63);
            assertThrows(IllegalArgumentException.class, () -> a.and(b));
            assertThrows(IllegalArgumentException.class, () -> a.or(b));
            assertThrows(IllegalArgumentException.class, () -> a.xor(b));
            assertThrows(IllegalArgumentException.class, () -> a.andNot(b));
            assertThrows(IllegalArgumentException.class, () -> a.intersects(b));
            assertEquals(1, a.cardinality());
            assertTrue(a.get(1));
            assertEquals(1, b.cardinality());
        }
    }

    @Test
    void allocationAndForeignOwnershipFailuresDoNotModifyMask() throws Exception {
        var budget = new MemoryBudget(CAPACITY);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(err(new InvalidScratchRequest(0, Long.BYTES)), PrimitiveBitSet.allocate(arena, 0));
            assertThrows(NullPointerException.class, () -> PrimitiveBitSet.allocate(null, SIZE));
            assertEquals(err(new ScratchCapacityExceeded(268435456, Long.BYTES, CAPACITY)),
                    PrimitiveBitSet.allocate(arena, Integer.MAX_VALUE));
            assertEquals(0, arena.usedBytes());
            var a = mask(arena, SIZE);
            a.set(0);
            var pool = Executors.newSingleThreadExecutor();
            try {
                var result = pool.submit(() -> {
                    try (var foreign = new MemoryScope(new MemoryBudget(CAPACITY), MemoryBackend.HEAP)) {
                        var storage = foreign.allocateArena(CAPACITY)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        var b = mask(storage, SIZE);
                        assertThrows(WrongThreadException.class, () -> a.or(b));
                        assertThrows(WrongThreadException.class, () -> b.and(a));
                        assertEquals(0, b.cardinality());
                    }
                });
                result.get(5, TimeUnit.SECONDS);
                var write = pool.submit(() -> a.set(64));
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> write.get(5, TimeUnit.SECONDS)).getCause());
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, a.cardinality());
        }
    }
}
