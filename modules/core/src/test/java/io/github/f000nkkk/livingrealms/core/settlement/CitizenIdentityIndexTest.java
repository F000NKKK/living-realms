package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenIdentityIndexTest {
    @Test
    void exactKeysSurviveCollisionsAndBoundedAdmission() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CitizenIdentityIndex.MEMORY_BYTES);
            CitizenIdentityIndex index;
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(CitizenIdentityIndex.MEMORY_BYTES).ok().toOptional().orElseThrow();
                index = CitizenIdentityIndex.allocate(arena).ok().toOptional().orElseThrow();
                assertEquals(0, index.size());
                assertEquals(-1L, index.handle(new UUID(0, 0)));
                assertFalse(index.tryPublish(new UUID(0, 0), -1));
                // All these distinct keys hash to the same initial slot.
                for (int i = 0; i < CitizenPopulation.MAX_ADMISSION_ROWS; i++) {
                    var id = new UUID(Long.rotateLeft(i, 17), i);
                    long handle = ((long) i << 32) | i;
                    index.publish(id, handle);
                    assertEquals(handle, index.handle(id));
                }
                assertEquals(CitizenPopulation.MAX_ADMISSION_ROWS, index.size());
                assertFalse(index.tryPublish(new UUID(0, 0), 999));
                assertThrows(IllegalStateException.class, () -> index.publish(new UUID(0, 0), 999));
                long collision = 1;
                while ((io.github.f000nkkk.livingrealms.foundation.identity.HashMix.longToInt(
                        Long.rotateLeft(collision, 17)) & 511) != 0) collision++;
                assertEquals(-1L, index.handle(new UUID(0, collision)));
                assertFalse(index.tryPublish(new UUID(17, 0), 1));
                assertEquals(-1L, index.handle(new UUID(17, 0)));
                assertEquals(-1L, index.handle(new UUID(0, 999)));
                assertEquals(0L, index.handle(new UUID(0, 0)));
                assertThrows(NullPointerException.class, () -> index.handle(null));
                assertThrows(NullPointerException.class, () -> index.tryPublish(null, 0));
            }
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, index::size);
        }
    }

    private static UUID atHome(int home, int mask, long start) {
        long value = start;
        while ((io.github.f000nkkk.livingrealms.foundation.identity.HashMix.longToInt(value) & mask) != home) value++;
        return new UUID(value, 0);
    }

    @Test
    void deletionAndReplacementPreserveWrappedProbeChainsAndRejectStaleGenerations() {
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenIdentityIndex.memoryBytes(8);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var index = CitizenIdentityIndex.allocate(scope.allocateArena(bytes).ok().toOptional().orElseThrow(), 8)
                        .ok().toOptional().orElseThrow();
                assertEquals(4, index.capacity());
                var a = atHome(7, 7, 0);
                var b = atHome(7, 7, a.getMostSignificantBits() + 1);
                var c = atHome(1, 7, 0);
                var d = atHome(7, 7, b.getMostSignificantBits() + 1);
                index.publish(a, 0);
                index.publish(b, 1);
                index.publish(c, 2);
                index.publish(d, 3);
                long newer = (1L << 32) | 1L;
                assertFalse(index.replace(b, 9, newer));
                assertFalse(index.replace(b, 1, -1));
                assertFalse(index.replace(new UUID(0, 0), 0, newer));
                assertTrue(index.replace(b, 1, newer));
                assertEquals(newer, index.handle(b));
                assertFalse(index.remove(b, 1));
                assertFalse(index.remove(new UUID(0, 0), 0));
                assertTrue(index.remove(a, 0));
                assertEquals(-1L, index.handle(a));
                assertEquals(newer, index.handle(b));
                assertEquals(2L, index.handle(c));
                assertEquals(3L, index.handle(d));
                assertEquals(3, index.size());
                assertTrue(index.tryPublish(a, 1L << 32));
                assertEquals(1L << 32, index.handle(a));
                assertTrue(index.remove(b, newer));
                assertTrue(index.remove(c, 2));
                assertTrue(index.remove(d, 3));
                assertTrue(index.remove(a, 1L << 32));
                assertEquals(0, index.size());
                assertEquals(-1L, index.handle(d));
                assertThrows(NullPointerException.class, () -> index.remove(null, 0));
                assertThrows(NullPointerException.class, () -> index.replace(null, 0, 1));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void coldRehashIsBoundedAndLeavesSourceIntactOnFailureOrSuccess() {
        for (var backend : MemoryBackend.values()) {
            int small = CitizenIdentityIndex.memoryBytes(8);
            int large = CitizenIdentityIndex.memoryBytes(32);
            var budget = new MemoryBudget(small + large);
            try (var first = new MemoryScope(budget, backend);
                    var second = new MemoryScope(budget, backend)) {
                var source = CitizenIdentityIndex.allocate(first.allocateArena(small).ok().toOptional().orElseThrow(), 8)
                        .ok().toOptional().orElseThrow();
                for (int i = 0; i < 4; i++) source.publish(new UUID(0, i), i);
                var arena = second.allocateArena(large).ok().toOptional().orElseThrow();
                assertTrue(source.copyTo(arena, 4).isErr());
                assertEquals(0, arena.usedBytes());
                var target = source.copyTo(arena, 32).ok().toOptional().orElseThrow();
                assertEquals(16, target.capacity());
                assertEquals(4, target.size());
                assertTrue(source.copyTo(arena, 32).isErr());
                for (int i = 0; i < 4; i++) {
                    assertEquals(i, target.handle(new UUID(0, i)));
                    assertEquals(i, source.handle(new UUID(0, i)));
                }
                assertTrue(target.remove(new UUID(0, 1), 1));
                assertEquals(1L, source.handle(new UUID(0, 1)));
                assertTrue(target.tryPublish(new UUID(0, 42), Long.MAX_VALUE));
                assertEquals(Long.MAX_VALUE, target.handle(new UUID(0, 42)));
                assertEquals(-1L, source.handle(new UUID(0, 42)));
                assertEquals(4, source.size());
                assertThrows(NullPointerException.class, () -> source.copyTo(null, 8));
            }
            assertEquals(0, budget.reservedBytes());
        }
        for (int slots : new int[]{0, 1, 3, (1 << 26) + 1}) {
            assertThrows(IllegalArgumentException.class, () -> CitizenIdentityIndex.memoryBytes(slots));
        }
        assertEquals(48, CitizenIdentityIndex.memoryBytes(2));
        assertEquals(1_610_612_736, CitizenIdentityIndex.memoryBytes(1 << 26));
    }

    @Test
    void randomizedOperationsMatchReferenceMapOnBothMemoryBackends() {
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenIdentityIndex.memoryBytes(128);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var index = CitizenIdentityIndex.allocate(scope.allocateArena(bytes).ok().toOptional().orElseThrow(), 128)
                        .ok().toOptional().orElseThrow();
                var expected = new java.util.HashMap<UUID, Long>();
                var random = new java.util.Random(0x5EEDL);
                var keys = new UUID[96];
                for (int i = 0; i < keys.length; i++) {
                    keys[i] = i % 2 == 0 ? new UUID(Long.rotateLeft(i, 17), i)
                            : new UUID(random.nextLong(), random.nextLong());
                }
                for (int step = 0; step < 4000; step++) {
                    var id = keys[random.nextInt(keys.length)];
                    var prior = expected.get(id);
                    long handle = ((long) step << 32) | random.nextInt(256);
                    long observed = prior != null && random.nextBoolean() ? prior : -1;
                    switch (random.nextInt(4)) {
                        case 0 -> {
                            boolean allowed = prior == null && expected.size() < 64;
                            assertEquals(allowed, index.tryPublish(id, handle));
                            if (allowed) expected.put(id, handle);
                        }
                        case 1 -> {
                            boolean allowed = prior != null && prior == observed;
                            assertEquals(allowed, index.remove(id, observed));
                            if (allowed) expected.remove(id);
                        }
                        case 2 -> {
                            boolean allowed = prior != null && prior == observed;
                            assertEquals(allowed, index.replace(id, observed, handle));
                            if (allowed) expected.put(id, handle);
                        }
                        default -> assertEquals(expected.getOrDefault(id, -1L).longValue(), index.handle(id));
                    }
                    assertEquals(expected.size(), index.size());
                    for (var key : keys) {
                        assertEquals(expected.getOrDefault(key, -1L).longValue(), index.handle(key),
                                "step " + step + ", UUID " + key);
                    }
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedAllocationDoesNotConsumeArena() {
        var budget = new MemoryBudget(64);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(64).ok().toOptional().orElseThrow();
            assertTrue(CitizenIdentityIndex.allocate(arena).isErr());
            assertEquals(0, arena.usedBytes());
        }
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> CitizenIdentityIndex.allocate(null));
    }
}
