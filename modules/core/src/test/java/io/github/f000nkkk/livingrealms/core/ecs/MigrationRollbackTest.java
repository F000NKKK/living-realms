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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class MigrationRollbackTest {

    private static final int REGISTRY_BYTES = 128;
    private static final int TOTAL_BYTES = 512;

    private static NamespacedId id(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id("a"), 1,
                List.of(new ComponentField(id("value"), ArenaColumnType.LONG))));
        builder.register(new ComponentSchema(id("b"), 1,
                List.of(new ComponentField(id("extra"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout layout(ComponentTypeRegistry catalog, boolean extended) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog,
                extended ? List.of(id("a"), id("b")) : List.of(id("a"))));
    }

    private static int add(EcsStorage store, ArchetypeLayout layout, int capacity) {
        return store.addChunk(layout, capacity).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void failedTransferToOccupiedChunkKeepsSourceAndTargetConsistent() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL_BYTES);
            var catalog = catalog();
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 4, catalog, TOTAL_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int source = add(store, layout(catalog, false), 2);
                int target = add(store, layout(catalog, true), 2);
                long a = store.tryCreateLocal(source);
                long b = store.tryCreateLocal(source);
                long c = store.tryCreateLocal(target);
                store.setLong(a, 0, 0, 42L);
                store.setLong(b, 0, 0, 83L);
                store.setLong(c, 0, 0, 99L);
                store.setInt(c, 1, 0, 7);
                long reserved = budget.reservedBytes();
                var failure = new IllegalStateException("Injected precommit failure");
                assertSame(failure, assertThrows(IllegalStateException.class,
                        () -> store.relocateLocal(a, target, () -> { throw failure; })));
                assertEquals(3, store.size());
                assertEquals(2, store.chunkCount());
                assertEquals(reserved, budget.reservedBytes());
                assertEquals(EntityLocationIndex.pack(source, 0), store.locationOf(a));
                assertEquals(EntityLocationIndex.pack(source, 1), store.locationOf(b));
                assertEquals(EntityLocationIndex.pack(target, 0), store.locationOf(c));
                assertEquals(42L, store.getLong(a, 0, 0));
                assertEquals(83L, store.getLong(b, 0, 0));
                assertEquals(99L, store.getLong(c, 0, 0));
                assertEquals(7, store.getInt(c, 1, 0));
                assertFalse(store.hasComponent(a, 1));
                assertEquals(RelocationStatus.MOVED, store.addComponent(a, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(EntityLocationIndex.pack(target, 1), store.locationOf(a));
                assertEquals(EntityLocationIndex.pack(source, 0), store.locationOf(b));
                assertEquals(0, store.getInt(a, 1, 0));
                assertEquals(42L, store.getLong(a, 0, 0));
                assertEquals(2, store.chunkCount());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedNewDestinationReturnsIndependentArenaBudgetAndKeepsSource() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL_BYTES);
            var catalog = catalog();
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 4, catalog, TOTAL_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int source = add(store, layout(catalog, false), 2);
                long a = store.tryCreateLocal(source);
                store.setLong(a, 0, 0, 123L);
                long address = store.locationOf(a);
                long reserved = budget.reservedBytes();
                var failure = new AssertionError("Injected failure after copying");
                assertSame(failure, assertThrows(AssertionError.class,
                        () -> store.changeComponent(a, 1, 2, true, () -> { throw failure; })));
                assertEquals(address, store.locationOf(a));
                assertEquals(123L, store.getLong(a, 0, 0));
                assertFalse(store.hasComponent(a, 1));
                assertEquals(1, store.size());
                assertEquals(1, store.chunkCount());
                assertEquals(reserved, budget.reservedBytes());
                assertEquals(RelocationStatus.MOVED, store.addComponent(a, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(EntityLocationIndex.pack(2, 0), store.locationOf(a));
                assertTrue(store.hasComponent(a, 1));
                assertEquals(123L, store.getLong(a, 0, 0));
                assertEquals(1, store.maintainEmptyChunks(1, new ChunkReclamationPolicy(0, 0, 8)));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void fixedArenaRetainsFailedDestinationForReuseAndEmptyTrackerStaysConsistent() {
        var budget = new MemoryBudget(TOTAL_BYTES);
        var catalog = catalog();
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, TOTAL_BYTES, 4, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            int source = add(store, layout(catalog, false), 2);
            long a = store.tryCreateLocal(source);
            store.setLong(a, 0, 0, 71L);
            assertThrows(IllegalStateException.class, () -> store.changeComponent(a, 1, 2, true,
                    () -> { throw new IllegalStateException(); }));
            assertEquals(2, store.chunkCount());
            assertEquals(EntityLocationIndex.pack(source, 0), store.locationOf(a));
            assertEquals(RelocationStatus.MOVED, store.addComponent(a, 1, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertEquals(EntityLocationIndex.pack(1, 0), store.locationOf(a));
            assertEquals(2, store.chunkCount());
            assertEquals(71L, store.getLong(a, 0, 0));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void emptyExistingDestinationRetainsOriginalIdleTimestampAfterRollback() {
        var catalog = catalog();
        var budget = new MemoryBudget(TOTAL_BYTES);
        try (var store = EcsStorage.openReclaimable(budget, MemoryBackend.NATIVE,
                REGISTRY_BYTES, 4, catalog, TOTAL_BYTES)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            int source = add(store, layout(catalog, false), 2);
            int target = add(store, layout(catalog, true), 2);
            long a = store.tryCreateLocal(source);
            var policy = new ChunkReclamationPolicy(10, 0, 8);
            assertEquals(0, store.maintainEmptyChunks(9, policy));
            assertThrows(IllegalStateException.class, () -> store.changeComponent(a, 1, 2, true,
                    () -> { throw new IllegalStateException(); }));
            assertEquals(1, store.maintainEmptyChunks(10, policy));
            assertFalse(store.reclaimEmptyChunk(target));
            assertEquals(1, store.chunkCount());
            assertEquals(EntityLocationIndex.pack(source, 0), store.locationOf(a));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void cleanupFailureIsSuppressedOnOriginalFailure() {
        var failure = new IllegalStateException("original");
        var cleanup = new AssertionError("cleanup");
        EcsStorage.rollbackCleanup(failure, () -> { throw cleanup; });
        assertEquals(1, failure.getSuppressed().length);
        assertSame(cleanup, failure.getSuppressed()[0]);
    }
}
