package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class AutomaticChunkTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final int BYTES = 512;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout data(ComponentTypeRegistry catalog) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
    }

    private static long create(EcsStorage store, ArchetypeLayout layout, int capacity) {
        return store.tryCreateLocal(layout, capacity).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void selectsMatchingChunksAndReusesFreedRowsBeforeGrowing() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var catalog = catalog();
            try (var store = EcsStorage.open(budget, backend, BYTES, 5, catalog)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var layout = data(catalog);
                var empty = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
                assertThrows(NullPointerException.class, () -> store.tryCreateLocal(null, 2));
                assertThrows(IllegalArgumentException.class, () -> store.tryCreateLocal(data(catalog()), 2));
                assertThrows(IllegalArgumentException.class, () -> store.tryCreateLocal(layout, 0));
                long a = create(store, layout, 2);
                long b = create(store, data(catalog), 2);
                assertEquals(1, store.chunkCount());
                assertEquals(EntityLocationIndex.pack(0, 0), store.locationOf(a));
                assertEquals(EntityLocationIndex.pack(0, 1), store.locationOf(b));
                long c = create(store, empty, 2);
                assertEquals(EntityLocationIndex.pack(1, 0), store.locationOf(c));
                long d = create(store, layout, 2);
                assertEquals(EntityLocationIndex.pack(2, 0), store.locationOf(d));
                store.setInt(b, 0, 0, 42);
                assertTrue(store.destroyLocal(a));
                long reused = create(store, layout, 2);
                assertEquals(EntityLocationIndex.pack(0, 1), store.locationOf(reused));
                assertEquals(42, store.getInt(b, 0, 0));
                assertEquals(0, store.getInt(reused, 0, 0));
                assertEquals(3, store.chunkCount());
                long last = create(store, empty, 2);
                assertEquals(EntityLocationIndex.pack(1, 1), store.locationOf(last));
                assertEquals(5, store.size());
                assertEquals(GenerationalSlots.NO_HANDLE, create(store, layout, 2));
                assertEquals(3, store.chunkCount());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationRejectionDoesNotCreateEntityOrChunkAndCapacityIsClamped() {
        var catalog = catalog();
        var layout = data(catalog);
        // two entity slots: registry ends at 36, index at 64; one data row needs 12 more bytes.
        var budget = new MemoryBudget(76);
        try (var store = EcsStorage.open(budget, MemoryBackend.NATIVE, 76, 2, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertTrue(store.tryCreateLocal(layout, 2).isErr());
            assertEquals(0, store.size());
            assertEquals(0, store.chunkCount());
            long a = create(store, layout, 1);
            assertEquals(1, store.size());
            assertEquals(1, store.chunkCount());
            assertTrue(store.tryCreateLocal(layout, 2).isErr());
            assertEquals(1, store.size());
            assertEquals(1, store.chunkCount());
            assertTrue(store.destroyLocal(a));
            long reused = create(store, layout, 2);
            assertEquals(1, store.chunkCount());
            assertEquals(EntityLocationIndex.pack(0, 0), store.locationOf(reused));
        }
        assertEquals(0, budget.reservedBytes());
        var small = new MemoryBudget(44);
        // one entity: registry 20, generation 4, address 8, chunk 12.
        try (var store = EcsStorage.open(small, MemoryBackend.HEAP, 44, 1, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            long handle = create(store, layout, 100);
            assertEquals(EntityLocationIndex.pack(0, 0), store.locationOf(handle));
            assertEquals(GenerationalSlots.NO_HANDLE, create(store, layout, 100));
            assertEquals(1, store.chunkCount());
        }
        assertEquals(0, small.reservedBytes());
    }
}
