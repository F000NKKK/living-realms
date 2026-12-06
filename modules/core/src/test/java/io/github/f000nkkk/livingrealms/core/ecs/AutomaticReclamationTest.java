package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class AutomaticReclamationTest {

    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final int REGISTRY_BYTES = 256;
    private static final int TOTAL = 512;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static int add(EcsStorage store, ArchetypeLayout layout) {
        return store.addChunk(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void delayReserveAndBoundedInspectionApplyToBothBackends() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL);
            var catalog = catalog();
            var a = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(TAG)));
            var b = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 8, catalog, TOTAL)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var policy = new ChunkReclamationPolicy(10, 1, 1);
                int b0 = add(store, b);
                int a0 = add(store, a);
                int a1 = add(store, a);
                assertEquals(0, store.maintainEmptyChunks(9, policy));
                // Rotating inspection reaches both signatures despite one reserved candidate.
                assertEquals(1, store.maintainEmptyChunks(10, policy));
                assertEquals(0, store.maintainEmptyChunks(10, policy));
                assertEquals(0, store.maintainEmptyChunks(10, policy));
                assertEquals(2, store.chunkCount());
                assertEquals(REGISTRY_BYTES + 32, budget.reservedBytes());
                assertFalse(store.reclaimEmptyChunk(a0));
                long entity = store.tryCreateLocal(a1);
                assertEquals(0, store.maintainEmptyChunks(20, new ChunkReclamationPolicy(0, 1, 8)));
                assertTrue(store.isLiveLocal(entity));
                assertTrue(store.destroyLocal(entity));
                assertEquals(1, store.maintainEmptyChunks(29, new ChunkReclamationPolicy(10, 0, 8)));
                assertFalse(store.reclaimEmptyChunk(b0));
                assertEquals(1, store.chunkCount());
                assertEquals(1, store.maintainEmptyChunks(30, new ChunkReclamationPolicy(10, 0, 8)));
                assertEquals(0, store.chunkCount());
                assertEquals(REGISTRY_BYTES, budget.reservedBytes());
                assertThrows(IllegalArgumentException.class, () -> store.maintainEmptyChunks(29, policy));
                assertThrows(NullPointerException.class, () -> store.maintainEmptyChunks(30, null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void partiallyOccupiedChunkNeverBecomesReclamationCandidate() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL);
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(TAG)));
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 8, catalog, TOTAL)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int id = add(store, layout);
                long first = store.tryCreateLocal(id);
                long second = store.tryCreateLocal(id);
                var policy = new ChunkReclamationPolicy(0, 0, 8);
                assertTrue(store.destroyLocal(first));
                assertEquals(0, store.maintainEmptyChunks(1, policy));
                assertTrue(store.isLiveLocal(second));
                assertEquals(REGISTRY_BYTES + 16, budget.reservedBytes());
                assertTrue(store.destroyLocal(second));
                assertEquals(1, store.maintainEmptyChunks(2, policy));
                assertEquals(REGISTRY_BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void trackerRotationAndCountsStayConsistent() {
        var catalog = catalog();
        var signature = ArchetypeSignature.of(catalog, List.of());
        var tracker = new EmptyChunkTracker();
        assertEquals(0, tracker.count(signature));
        tracker.add(1, signature, 3);
        tracker.add(2, signature, 4);
        assertEquals(2, tracker.size());
        assertEquals(2, tracker.count(signature));
        assertEquals(new EmptyChunkTracker.Candidate(1, signature, 3), tracker.rotateFirst());
        assertEquals(new EmptyChunkTracker.Candidate(2, signature, 4), tracker.rotateFirst());
        tracker.remove(1);
        tracker.remove(1);
        assertEquals(1, tracker.count(signature));
        tracker.remove(2);
        assertEquals(0, tracker.count(signature));
        tracker.add(3, signature, 5);
        tracker.clear();
        assertEquals(0, tracker.size());
        assertEquals(0, tracker.count(signature));
    }

    @Test
    void policyValidationAndFixedArenaExclusion() {
        assertThrows(IllegalArgumentException.class, () -> new ChunkReclamationPolicy(-1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ChunkReclamationPolicy(0, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ChunkReclamationPolicy(0, 0, 0));
        var catalog = catalog();
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
        try (var store = EcsStorage.open(new MemoryBudget(TOTAL), MemoryBackend.HEAP, TOTAL, 4, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            int id = add(store, layout);
            long entity = store.tryCreateLocal(id);
            assertTrue(store.destroyLocal(entity));
            assertEquals(0, store.maintainEmptyChunks(Long.MAX_VALUE, new ChunkReclamationPolicy(0, 0, 1)));
            assertEquals(1, store.chunkCount());
        }
    }
}
