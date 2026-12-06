package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

final class EntityRegistryTest {

    private static final int CAPACITY = 3;
    private static final int BYTES = 128;

    @Test
    void scopedIdentityDenseIterationAndReuse() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2 * BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var otherArena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var registry = EntityRegistry.allocate(arena, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var other = EntityRegistry.allocate(otherArena, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertNotEquals(registry.registryId(), other.registryId());
            assertEquals(CAPACITY, registry.capacity());
            assertEquals(17 * CAPACITY, registry.byteSize());
            assertEquals(0, registry.size());
            var a = registry.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
            long b = registry.tryCreateLocal();
            long c = registry.tryCreateLocal();
            var foreign = other.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
            assertEquals(a.handle(), foreign.handle());
            assertTrue(registry.isLive(a));
            assertFalse(registry.isLive(foreign));
            assertFalse(registry.destroy(foreign));
            assertTrue(other.isLive(foreign));
            assertEquals(CAPACITY, registry.size());
            assertTrue(registry.tryCreate().isNone());
            assertEquals(GenerationalSlots.NO_HANDLE, registry.tryCreateLocal());
            assertEquals(a, registry.referenceAt(0));
            assertEquals(b, registry.handleAt(1));
            assertEquals(c, registry.handleAt(2));
            assertEquals(2, registry.denseIndexLocal(c));
            assertTrue(registry.destroyLocal(b));
            assertFalse(registry.destroyLocal(b));
            assertFalse(registry.isLiveLocal(b));
            assertEquals(c, registry.handleAt(1));
            assertEquals(1, registry.denseIndexLocal(c));
            var reused = registry.tryCreate().unwrapOrElse(() -> { throw new AssertionError(); });
            assertEquals((int) b, (int) reused.handle());
            assertNotEquals(b, reused.handle());
            assertTrue(registry.isLive(reused));
            assertFalse(registry.isLive(new EntityRef(registry.registryId(), b)));
            assertTrue(registry.destroy(a));
            assertFalse(registry.destroy(a));
            assertThrows(IndexOutOfBoundsException.class, () -> registry.handleAt(registry.size()));
            assertThrows(IllegalArgumentException.class, () -> registry.denseIndexLocal(b));
            assertThrows(NullPointerException.class, () -> registry.isLive(null));
            assertThrows(NullPointerException.class, () -> registry.destroy(null));
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> registry.isLive(foreign));
            assertThrows(IllegalStateException.class, () -> registry.destroy(foreign));
        }
    }

    @Test
    void allocationAndReferencePublicationFailuresDoNotLeakLiveEntities() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(EntityRegistry.allocate(arena, 100).isErr());
            assertEquals(0, arena.usedBytes());
            var registry = EntityRegistry.allocate(arena, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(IllegalStateException.class, () -> registry.tryCreate((id, handle) -> {
                throw new IllegalStateException("Injected reference creation failure");
            }));
            assertEquals(0, registry.size());
            assertTrue(registry.tryCreate().isSome());
        }
    }

    @Test
    void invalidReferencesAreRejected() {
        var id = java.util.UUID.randomUUID();
        assertThrows(NullPointerException.class, () -> new EntityRef(null, 0));
        assertThrows(IllegalArgumentException.class, () -> new EntityRef(id, -1));
        assertThrows(IllegalArgumentException.class, () -> new EntityRef(id, 0x8000000000000000L));
        assertEquals(0L, new EntityRef(id, 0).handle());
    }
}
