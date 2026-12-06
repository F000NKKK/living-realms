package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class EntityRelocationTest {

    private static final int REGISTRY_BYTES = 128;
    private static final int TOTAL_BYTES = 512;

    private static NamespacedId id(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id("a"), 1,
                List.of(new ComponentField(id("old"), ArenaColumnType.INT))));
        builder.register(new ComponentSchema(id("b"), 1,
                List.of(new ComponentField(id("value"), ArenaColumnType.LONG))));
        builder.register(new ComponentSchema(id("c"), 1,
                List.of(new ComponentField(id("new"), ArenaColumnType.FLOAT))));
        return builder.build(Revision.INITIAL);
    }

    private static int add(EcsStorage store, ArchetypeLayout layout, int capacity) {
        return store.addChunk(layout, capacity).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void migrationPreservesHandleAndRepairsSwapAndOccupancyIndices() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL_BYTES);
            var catalog = catalog();
            var from = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(id("a"), id("b"))));
            var to = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(id("b"), id("c"))));
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 4, catalog, TOTAL_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int source = add(store, from, 2);
                int target = add(store, to, 2);
                long a = store.tryCreateLocal(source);
                long b = store.tryCreateLocal(source);
                long c = store.tryCreateLocal(target);
                store.setInt(a, 0, 0, 17);
                store.setLong(a, 1, 0, 42L);
                store.setLong(b, 1, 0, 83L);
                store.setLong(c, 1, 0, 99L);
                assertEquals(RelocationStatus.ENTITY_NOT_FOUND, store.relocateLocal(-1, target));
                assertEquals(RelocationStatus.UNCHANGED, store.relocateLocal(a, source));
                assertThrows(IndexOutOfBoundsException.class, () -> store.relocateLocal(a, 100));
                long before = budget.reservedBytes();
                assertEquals(RelocationStatus.MOVED, store.relocateLocal(a, target));
                assertEquals(before, budget.reservedBytes());
                assertEquals(3, store.size());
                assertTrue(store.isLiveLocal(a));
                assertEquals(EntityLocationIndex.pack(target, 1), store.locationOf(a));
                assertEquals(EntityLocationIndex.pack(source, 0), store.locationOf(b));
                assertEquals(EntityLocationIndex.pack(target, 0), store.locationOf(c));
                assertEquals(42L, store.getLong(a, 1, 0));
                assertEquals(83L, store.getLong(b, 1, 0));
                assertEquals(99L, store.getLong(c, 1, 0));
                assertEquals(0.0f, store.getFloat(a, 2, 0));
                assertThrows(IllegalArgumentException.class, () -> store.getInt(a, 0, 0));
                assertEquals(RelocationStatus.TARGET_FULL, store.relocateLocal(b, target));
                assertEquals(EntityLocationIndex.pack(source, 0), store.locationOf(b));
                assertEquals(83L, store.getLong(b, 1, 0));
                long d = store.tryCreateLocal(from, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(source, 1), store.locationOf(d));
                assertTrue(store.destroyLocal(d));
                assertTrue(store.destroyLocal(c));
                assertEquals(EntityLocationIndex.pack(target, 0), store.locationOf(a));
                assertEquals(RelocationStatus.MOVED, store.relocateLocal(b, target));
                assertEquals(83L, store.getLong(b, 1, 0));
                assertEquals(0.0f, store.getFloat(b, 2, 0));
                assertEquals(1, store.maintainEmptyChunks(1, new ChunkReclamationPolicy(0, 0, 8)));
                assertEquals(1, store.chunkCount());
                assertFalse(store.reclaimEmptyChunk(target));
                assertEquals(2, store.size());
                assertTrue(store.destroyLocal(a));
                assertEquals(RelocationStatus.ENTITY_NOT_FOUND, store.relocateLocal(a, target));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void sameArchetypeRelocationWorksAtExhaustedRegistryCapacity() {
        var catalog = catalog();
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(id("b"))));
        var budget = new MemoryBudget(TOTAL_BYTES);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, TOTAL_BYTES, 2, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            int source = add(store, layout, 2);
            int target = add(store, layout, 2);
            long a = store.tryCreateLocal(source);
            long b = store.tryCreateLocal(source);
            store.setLong(a, 1, 0, 123L);
            store.setLong(b, 1, 0, 456L);
            assertEquals(RelocationStatus.MOVED, store.relocateLocal(a, target));
            assertEquals(RelocationStatus.MOVED, store.relocateLocal(b, target));
            assertEquals(2, store.size());
            assertEquals(123L, store.getLong(a, 1, 0));
            assertEquals(456L, store.getLong(b, 1, 0));
            assertEquals(EntityLocationIndex.pack(target, 0), store.locationOf(a));
            assertEquals(EntityLocationIndex.pack(target, 1), store.locationOf(b));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
