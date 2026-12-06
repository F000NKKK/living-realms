package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ChunkReclamationTest {

    private static final int REGISTRY_BYTES = 128;
    private static final int CHUNK_BYTES = 24;
    private static final int TOTAL = REGISTRY_BYTES + 2 * CHUNK_BYTES;
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout layout(ComponentTypeRegistry catalog) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
    }

    @Test
    void emptyChunkReclaimsBudgetAndDoesNotReuseIdentity() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL + CHUNK_BYTES);
            var catalog = catalog();
            var layout = layout(catalog);
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 4, catalog, TOTAL)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(REGISTRY_BYTES, budget.reservedBytes());
                assertEquals(0, store.addChunk(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(1, store.addChunk(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(TOTAL, budget.reservedBytes());
                assertTrue(store.addChunk(layout, 2).isErr());
                assertEquals(2, store.chunkCount());
                long a = store.tryCreateLocal(0);
                long b = store.tryCreateLocal(1);
                store.setInt(b, 0, 0, 42);
                assertFalse(store.reclaimEmptyChunk(0));
                assertTrue(store.destroyLocal(a));
                assertTrue(store.reclaimEmptyChunk(0));
                assertFalse(store.reclaimEmptyChunk(0));
                assertEquals(1, store.chunkCount());
                assertEquals(TOTAL - CHUNK_BYTES, budget.reservedBytes());
                assertThrows(IllegalArgumentException.class, () -> store.tryCreateLocal(0));
                assertEquals(42, store.getInt(b, 0, 0));
                assertEquals(2, store.addChunk(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); }));
                long c = store.tryCreateLocal(layout, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(2, 0), store.locationOf(c));
                assertEquals(TOTAL, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectedAllocationAndPublicationRestoreBudget() {
        var budget = new MemoryBudget(TOTAL);
        var catalog = catalog();
        var layout = layout(catalog);
        assertTrue(EcsStorage.openReclaimable(budget, MemoryBackend.NATIVE,
                REGISTRY_BYTES, 4, catalog, REGISTRY_BYTES - 1).isErr());
        assertEquals(0, budget.reservedBytes());
        try (var store = EcsStorage.openReclaimable(budget, MemoryBackend.NATIVE,
                REGISTRY_BYTES, 4, catalog, TOTAL).unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertTrue(store.addChunk(layout, Integer.MAX_VALUE).isErr());
            assertThrows(IllegalArgumentException.class, () -> store.addChunk(layout, 0));
            assertThrows(IllegalStateException.class, () -> store.addChunk(layout, 2, () -> {
                throw new IllegalStateException("Injected publication failure");
            }));
            assertEquals(REGISTRY_BYTES, budget.reservedBytes());
            assertEquals(0, store.chunkCount());
            assertEquals(0, store.addChunk(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertTrue(store.reclaimEmptyChunk(0));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void fixedArenaModeRetainsEmptyChunks() {
        var budget = new MemoryBudget(TOTAL);
        var catalog = catalog();
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, TOTAL, 4, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            store.addChunk(layout(catalog), 2);
            assertFalse(store.reclaimEmptyChunk(0));
            assertEquals(1, store.chunkCount());
            assertEquals(TOTAL, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
