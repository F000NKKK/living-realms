package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class EntityLocationIndexTest {

    private static final int CAPACITY = 3;
    private static final int BYTES = 256;

    @Test
    void packedAddressesCoverFullNonnegativeRange() {
        for (int chunk : new int[]{0, 1, Integer.MAX_VALUE}) {
            for (int row : new int[]{0, 1, Integer.MAX_VALUE}) {
                long address = EntityLocationIndex.pack(chunk, row);
                assertTrue(address != EntityLocationIndex.ABSENT);
                assertEquals(chunk, EntityLocationIndex.chunkId(address));
                assertEquals(row, EntityLocationIndex.row(address));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> EntityLocationIndex.pack(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> EntityLocationIndex.pack(0, -1));
        for (long invalid : new long[]{0L, 1L, -1L, 0x8000000100000000L, 0x0000000180000000L}) {
            assertThrows(IllegalArgumentException.class, () -> EntityLocationIndex.chunkId(invalid));
            assertThrows(IllegalArgumentException.class, () -> EntityLocationIndex.row(invalid));
        }
    }

    @Test
    void bindingMoveAndReuseAreGenerationSafe() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = EntityRegistry.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var foreign = EntityRegistry.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var index = EntityLocationIndex.allocate(arena, registry)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(CAPACITY, index.capacity());
                assertEquals(12L * CAPACITY, index.byteSize());
                var a = registry.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
                var b = registry.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
                var other = foreign.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
                long first = EntityLocationIndex.pack(0, 0);
                long second = EntityLocationIndex.pack(1, 2);
                long third = EntityLocationIndex.pack(1, 3);
                assertEquals(EntityLocationIndex.ABSENT, index.find(a));
                assertEquals(EntityLocationIndex.ABSENT, index.findLocal(-1));
                assertFalse(index.tryBind(-1, first));
                assertTrue(index.tryBind(a.handle(), first));
                assertFalse(index.tryBind(a.handle(), second));
                assertEquals(first, index.find(a));
                assertEquals(EntityLocationIndex.ABSENT, index.find(other));
                assertThrows(NullPointerException.class, () -> index.find(null));
                assertTrue(index.tryBind(b.handle(), second));
                assertFalse(index.tryMove(a.handle(), second, third));
                assertFalse(index.tryUnbind(a.handle(), second));
                assertTrue(index.tryMove(a.handle(), first, third));
                assertEquals(third, index.findLocal(a.handle()));
                assertEquals(second, index.find(b));
                assertTrue(index.tryUnbind(a.handle(), third));
                assertFalse(index.tryUnbind(a.handle(), third));
                assertEquals(EntityLocationIndex.ABSENT, index.find(a));
                assertTrue(index.tryBind(a.handle(), first));
                // Defensive check for an incorrectly destroyed, still-bound entity.
                assertTrue(registry.destroy(a));
                assertEquals(EntityLocationIndex.ABSENT, index.findLocal(a.handle()));
                var reused = registry.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
                assertEquals((int) a.handle(), (int) reused.handle());
                assertEquals(EntityLocationIndex.ABSENT, index.find(reused));
                assertTrue(index.tryBind(reused.handle(), third));
                assertEquals(third, index.find(reused));
                assertEquals(EntityLocationIndex.ABSENT, index.find(a));
                assertFalse(index.tryMove(a.handle(), third, first));
                assertFalse(index.tryUnbind(a.handle(), third));
                assertEquals(third, index.find(reused));
                assertThrows(IllegalArgumentException.class, () -> index.tryBind(reused.handle(), 0));
                assertThrows(IllegalArgumentException.class, () -> index.tryMove(reused.handle(), 0, first));
                assertThrows(IllegalArgumentException.class, () -> index.tryMove(reused.handle(), third, 0));
                assertThrows(IllegalArgumentException.class, () -> index.tryUnbind(reused.handle(), 0));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationFailureLeavesArenaUnchangedAndClosedIndexRejectsAccess() {
        var scope = new MemoryScope(new MemoryBudget(40));
        var arena = scope.allocateArena(40).unwrapOrElse(error -> { throw new AssertionError(error); });
        var registry = EntityRegistry.allocate(arena, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
        int before = arena.usedBytes();
        assertTrue(EntityLocationIndex.allocate(arena, registry).isErr());
        assertEquals(before, arena.usedBytes());
        assertThrows(NullPointerException.class, () -> EntityLocationIndex.allocate(null, registry));
        assertThrows(NullPointerException.class, () -> EntityLocationIndex.allocate(arena, null));
        scope.close();
        var otherScope = new MemoryScope(new MemoryBudget(BYTES));
        var otherArena = otherScope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        var otherRegistry = EntityRegistry.allocate(otherArena, 2)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var index = EntityLocationIndex.allocate(otherArena, otherRegistry)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var ref = otherRegistry.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
        otherScope.close();
        assertThrows(IllegalStateException.class, () -> index.findLocal(-1));
        assertThrows(IllegalStateException.class, () -> index.find(ref));
    }
}
