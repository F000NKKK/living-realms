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

final class StructuralMutationTest {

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
                List.of(new ComponentField(id("value"), ArenaColumnType.FLOAT))));
        builder.register(new ComponentSchema(id("c"), 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    @Test
    void structuralChangesReuseChunksAndPreserveRetainedFields() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL_BYTES);
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(id("a"))));
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, 4, catalog, TOTAL_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int source = store.addChunk(layout, 4).unwrapOrElse(error -> { throw new AssertionError(error); });
                long a = store.tryCreateLocal(source);
                long b = store.tryCreateLocal(source);
                long c = store.tryCreateLocal(source);
                long d = store.tryCreateLocal(source);
                store.setLong(a, 0, 0, 42L);
                store.setLong(b, 0, 0, 83L);
                assertTrue(store.hasComponent(a, 0));
                assertFalse(store.hasComponent(a, 1));
                assertFalse(store.hasComponent(-1, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> store.hasComponent(a, 3));
                assertThrows(IndexOutOfBoundsException.class, () -> store.addComponent(a, -1, 2));
                assertThrows(IllegalArgumentException.class, () -> store.addComponent(a, 1, 0));
                assertEquals(RelocationStatus.ENTITY_NOT_FOUND, store.addComponent(-1, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(RelocationStatus.UNCHANGED, store.addComponent(a, 0, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(RelocationStatus.UNCHANGED, store.removeComponent(a, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(RelocationStatus.MOVED, store.addComponent(a, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(2, store.chunkCount());
                assertEquals(4, store.size());
                assertTrue(store.hasComponent(a, 1));
                assertEquals(42L, store.getLong(a, 0, 0));
                assertEquals(0.0f, store.getFloat(a, 1, 0));
                store.setFloat(a, 1, 0, 7.5f);
                assertEquals(RelocationStatus.MOVED, store.addComponent(b, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertEquals(2, store.chunkCount());
                assertEquals(83L, store.getLong(b, 0, 0));
                assertEquals(0.0f, store.getFloat(b, 1, 0));
                assertEquals(RelocationStatus.MOVED, store.addComponent(a, 2, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertTrue(store.hasComponent(a, 2));
                assertEquals(7.5f, store.getFloat(a, 1, 0));
                assertEquals(RelocationStatus.MOVED, store.removeComponent(a, 2, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertFalse(store.hasComponent(a, 2));
                assertEquals(7.5f, store.getFloat(a, 1, 0));
                assertEquals(RelocationStatus.MOVED, store.removeComponent(a, 1, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertFalse(store.hasComponent(a, 1));
                assertEquals(42L, store.getLong(a, 0, 0));
                assertEquals(source, EntityLocationIndex.chunkId(store.locationOf(a)));
                assertTrue(store.isLiveLocal(c));
                assertTrue(store.isLiveLocal(d));
                assertEquals(4, store.size());
                assertEquals(3, store.chunkCount());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationRejectionLeavesSourceAndBudgetUnchanged() {
        var catalog = catalog();
        var budget = new MemoryBudget(REGISTRY_BYTES + 16);
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(id("a"))));
        try (var store = EcsStorage.openReclaimable(budget, MemoryBackend.NATIVE,
                REGISTRY_BYTES, 2, catalog, REGISTRY_BYTES + 16)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            int source = store.addChunk(layout, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            long a = store.tryCreateLocal(source);
            store.setLong(a, 0, 0, 93L);
            long address = store.locationOf(a);
            long reserved = budget.reservedBytes();
            assertTrue(store.addComponent(a, 1, 1).isErr());
            assertEquals(address, store.locationOf(a));
            assertEquals(93L, store.getLong(a, 0, 0));
            assertFalse(store.hasComponent(a, 1));
            assertEquals(1, store.size());
            assertEquals(1, store.chunkCount());
            assertEquals(reserved, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
