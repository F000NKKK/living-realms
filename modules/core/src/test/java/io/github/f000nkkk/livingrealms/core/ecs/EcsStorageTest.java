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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class EcsStorageTest {

    private static final int BYTES = 512;
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        var fields = java.util.Arrays.stream(ArenaColumnType.values())
                .map(type -> new ComponentField(new NamespacedId("livingrealms",
                        type.name().toLowerCase(java.util.Locale.ROOT)), type)).toList();
        builder.register(new ComponentSchema(DATA, 1, fields));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout layout(ComponentTypeRegistry catalog) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
    }

    private static void write(EcsStorage store, long handle, int value) {
        store.setByte(handle, 0, 0, (byte) value);
        store.setShort(handle, 0, 1, (short) (value * 10));
        store.setInt(handle, 0, 2, value * 100);
        store.setLong(handle, 0, 3, value * 1000L);
        store.setFloat(handle, 0, 4, value * 0.5f);
        store.setDouble(handle, 0, 5, value * 0.25);
    }

    private static void check(EcsStorage store, long handle, int value) {
        assertEquals((byte) value, store.getByte(handle, 0, 0));
        assertEquals((short) (value * 10), store.getShort(handle, 0, 1));
        assertEquals(value * 100, store.getInt(handle, 0, 2));
        assertEquals(value * 1000L, store.getLong(handle, 0, 3));
        assertEquals(value * 0.5f, store.getFloat(handle, 0, 4));
        assertEquals(value * 0.25, store.getDouble(handle, 0, 5));
    }

    @Test
    void creationAndDestructionMaintainLocationsAcrossChunks() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var catalog = catalog();
            try (var store = EcsStorage.open(budget, backend, BYTES, 4, catalog)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(0, store.size());
                assertEquals(0, store.chunkCount());
                assertThrows(IllegalArgumentException.class, () -> store.addChunk(layout(catalog()), 2));
                assertTrue(store.addChunk(layout(catalog), 100).isErr());
                assertEquals(0, store.chunkCount());
                assertEquals(0, store.addChunk(layout(catalog), 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }).intValue());
                assertEquals(1, store.addChunk(layout(catalog), 3)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }).intValue());
                assertEquals(2, store.chunkCount());
                long a = store.tryCreateLocal(0);
                long b = store.tryCreateLocal(0);
                assertEquals(GenerationalSlots.NO_HANDLE, store.tryCreateLocal(0));
                long c = store.tryCreateLocal(1);
                long d = store.tryCreateLocal(1);
                assertEquals(GenerationalSlots.NO_HANDLE, store.tryCreateLocal(1));
                assertEquals(4, store.size());
                check(store, a, 0);
                write(store, a, 11);
                write(store, b, 22);
                write(store, c, 33);
                write(store, d, 44);
                assertEquals(EntityLocationIndex.pack(0, 1), store.locationOf(b));
                assertEquals(EntityLocationIndex.pack(1, 0), store.locationOf(c));
                assertTrue(store.destroyLocal(a));
                assertFalse(store.destroyLocal(a));
                assertFalse(store.isLiveLocal(a));
                assertEquals(EntityLocationIndex.ABSENT, store.locationOf(a));
                assertEquals(EntityLocationIndex.pack(0, 0), store.locationOf(b));
                check(store, b, 22);
                check(store, c, 33);
                check(store, d, 44);
                long reused = store.tryCreateLocal(1);
                assertEquals((int) a, (int) reused);
                assertTrue(store.isLiveLocal(reused));
                check(store, reused, 0);
                assertThrows(IllegalArgumentException.class, () -> store.getInt(a, 0, 2));
                assertThrows(IllegalArgumentException.class, () -> store.setInt(a, 0, 2, 1));
                assertTrue(store.destroyLocal(reused));
                assertEquals(3, store.size());
                assertEquals(EntityLocationIndex.pack(1, 1), store.locationOf(d));
                assertThrows(IndexOutOfBoundsException.class, () -> store.tryCreateLocal(2));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void openFailuresReleaseDedicatedScope() {
        var budget = new MemoryBudget(BYTES);
        var catalog = catalog();
        assertThrows(NullPointerException.class, () -> EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 1, null));
        assertThrows(IllegalArgumentException.class, () -> EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 0, catalog));
        assertTrue(EcsStorage.open(budget, MemoryBackend.NATIVE, BYTES + 1, 1, catalog).isErr());
        assertTrue(EcsStorage.open(budget, MemoryBackend.NATIVE, 1, 2, catalog).isErr());
        assertTrue(EcsStorage.open(budget, MemoryBackend.NATIVE, 40, 2, catalog).isErr());
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> EcsStorage.open(budget, MemoryBackend.NATIVE,
                BYTES, 2, catalog, () -> { throw new IllegalStateException("Injected failure"); }));
        assertEquals(0, budget.reservedBytes());
        var store = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 1, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        store.close();
        assertThrows(IllegalStateException.class, store::size);
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void zeroCapacityAndForeignQueryAreRejectedBeforeReuseOrEnumeration() {
        var budget = new MemoryBudget(BYTES);
        var catalog = catalog();
        var layout = layout(catalog);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 2, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var foreign = ArchetypeSignature.of(catalog(), List.of());
            assertThrows(IllegalArgumentException.class,
                    () -> store.matchingChunkIds(new QuerySpecification(foreign, foreign, foreign)));
            assertTrue(store.addChunk(layout, 2).isOk());
            assertThrows(IllegalArgumentException.class, () -> store.tryCreateLocal(layout, 0));
            assertEquals(0, store.size());
            assertEquals(1, store.chunkCount());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void systemPhaseRejectsEvenAnExhaustedSpawnAndProtectsMigrationTarget() {
        var budget = new MemoryBudget(2 * BYTES);
        var catalog = catalog();
        var layout = layout(catalog);
        try (var source = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 1, catalog)
                     .unwrapOrElse(error -> { throw new AssertionError(error); });
             var target = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 1, catalog)
                     .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            long entity = source.tryCreateLocal(layout, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            source.setInt(entity, 0, 2, 42);
            source.beginSystemExecution();
            try {
                assertThrows(IllegalStateException.class, () -> source.tryCreateLocal(layout, 1));
                assertThrows(IllegalStateException.class, source::pollDrain);
                assertThrows(IllegalStateException.class, () -> source.migrateTo(entity, target, 1,
                        () -> { throw new AssertionError("migration reached commit during system phase"); }));
                assertEquals(0, target.size());
                assertEquals(0, target.chunkCount());
            } finally {
                source.endSystemExecution();
            }
            assertEquals(42, source.getInt(entity, 0, 2));
            assertEquals(1, source.size());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void drainedStoreCannotReuseItsFreeChunkOrAttachNewBackgroundWork() {
        var budget = new MemoryBudget(BYTES);
        var catalog = catalog();
        var layout = layout(catalog);
        var pool = new SystemWorkerPool(1, 1);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 2, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertTrue(store.addChunk(layout, 2).isOk());
            store.beginDrain();
            assertTrue(store.pollDrain());
            assertThrows(IllegalStateException.class, () -> store.tryCreateLocal(layout, 2));
            assertThrows(IllegalStateException.class,
                    () -> store.openBackground(budget, MemoryBackend.HEAP, 1, pool, 1, new ParallelJobBudget(1)));
            assertEquals(0, store.size());
        } finally {
            pool.shutdown();
        }
        assertEquals(0, budget.reservedBytes());
    }
}
