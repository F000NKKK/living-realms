package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class QueryTraversalTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final int BYTES = 4096;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        var fields = java.util.Arrays.stream(ArenaColumnType.values())
                .map(type -> new ComponentField(new NamespacedId("livingrealms",
                        type.name().toLowerCase(java.util.Locale.ROOT)), type)).toList();
        builder.register(new ComponentSchema(DATA, 1, fields));
        return builder.build(Revision.INITIAL);
    }

    private static int add(EcsStorage store, ArchetypeLayout layout) {
        return store.addChunk(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void directRowsAndMutationBarrierAreValidOnBothBackends() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var data = ArchetypeSignature.of(catalog, List.of(DATA));
            var layout = new ArchetypeLayout(data);
            var plain = new ArchetypeLayout(empty);
            var budget = new MemoryBudget(BYTES);
            try (var store = EcsStorage.openReclaimable(budget, backend, 1024, 8, catalog, BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int first = add(store, layout);
                int second = add(store, layout);
                int unused = add(store, layout);
                int excluded = add(store, plain);
                long a = store.tryCreateLocal(first);
                long b = store.tryCreateLocal(first);
                long c = store.tryCreateLocal(second);
                store.tryCreateLocal(excluded);
                var plan = store.prepareQuery(new QuerySpecification(data, empty, empty));
                var seen = new HashSet<Long>();
                var views = new java.util.ArrayList<QueryChunk>();
                long before = budget.reservedBytes();
                plan.forEachChunk(chunk -> {
                    assertEquals(data, chunk.signature());
                    for (var prior : views) {
                        assertThrows(IllegalStateException.class, prior::size);
                    }
                    views.add(chunk);
                    assertThrows(IndexOutOfBoundsException.class, () -> chunk.handleAt(chunk.size()));
                    for (int row = 0; row < chunk.size(); row++) {
                        long handle = chunk.handleAt(row);
                        assertTrue(seen.add(handle));
                        chunk.setByte(row, 0, 0, (byte) 11);
                        chunk.setShort(row, 0, 1, (short) 22);
                        chunk.setInt(row, 0, 2, 33);
                        chunk.setLong(row, 0, 3, 44L);
                        chunk.setFloat(row, 0, 4, 55f);
                        chunk.setDouble(row, 0, 5, 66d);
                        assertEquals((byte) 11, chunk.getByte(row, 0, 0));
                        assertEquals((short) 22, chunk.getShort(row, 0, 1));
                        assertEquals(33, chunk.getInt(row, 0, 2));
                        assertEquals(44L, chunk.getLong(row, 0, 3));
                        assertEquals(55f, chunk.getFloat(row, 0, 4));
                        assertEquals(66d, chunk.getDouble(row, 0, 5));
                    }
                    assertEquals(55.0 * chunk.size(), chunk.sumFloats(0, 4));
                    chunk.addFloats(0, 4, 5);
                    chunk.addScaledFloats(0, 4, 0, 4, -0.5f);
                    assertEquals(30.0 * chunk.size(), chunk.sumFloats(0, 4));
                    assertThrows(IllegalArgumentException.class, () -> chunk.addFloats(0, 2, 1));
                    assertThrows(IllegalArgumentException.class, () -> chunk.addScaledFloats(0, 4, 0, 2, 1));
                    assertThrows(IllegalArgumentException.class, () -> chunk.addScaledFloats(0, 2, 0, 4, 1));
                    assertThrows(IllegalArgumentException.class, () -> chunk.sumFloats(0, 2));
                    assertEquals(30.0 * chunk.size(), chunk.sumFloats(0, 4));
                    chunk.addFloats(0, 4, 25);
                    assertThrows(IllegalStateException.class, () -> store.addChunk(layout, 1));
                    assertThrows(IllegalStateException.class, () -> store.reclaimEmptyChunk(unused));
                    assertThrows(IllegalStateException.class, () -> store.maintainEmptyChunks(1, null));
                    assertThrows(IllegalStateException.class, () -> store.tryCreateLocal(layout, 1));
                    assertThrows(IllegalStateException.class, () -> store.tryCreateLocal(second));
                    assertThrows(IllegalStateException.class, () -> store.relocateLocal(a, second));
                    assertThrows(IllegalStateException.class, () -> store.addComponent(a, 0, 1));
                    assertThrows(IllegalStateException.class, () -> store.removeComponent(a, 0, 1));
                    assertThrows(IllegalStateException.class, () -> store.destroyLocal(a));
                    assertThrows(IllegalStateException.class, store::close);
                    assertThrows(IllegalStateException.class, () -> plan.forEachChunk(ignored -> {}));
                    assertEquals(3, plan.count());
                });
                assertEquals(java.util.Set.of(a, b, c), seen);
                assertEquals(2, views.size());
                assertEquals(4, store.size());
                assertEquals(before, budget.reservedBytes());
                for (var view : views) {
                    assertThrows(IllegalStateException.class, view::size);
                    assertThrows(IllegalStateException.class, () -> view.addFloats(0, 4, 1));
                    assertThrows(IllegalStateException.class, () -> view.addScaledFloats(0, 4, 0, 4, 1));
                    assertThrows(IllegalStateException.class, () -> view.sumFloats(0, 4));
                }
                for (long handle : seen) {
                    assertEquals((byte) 11, store.getByte(handle, 0, 0));
                    assertEquals((short) 22, store.getShort(handle, 0, 1));
                    assertEquals(33, store.getInt(handle, 0, 2));
                    assertEquals(44L, store.getLong(handle, 0, 3));
                    assertEquals(55f, store.getFloat(handle, 0, 4));
                    assertEquals(66d, store.getDouble(handle, 0, 5));
                }
                assertTrue(store.destroyLocal(a));
                assertTrue(store.reclaimEmptyChunk(unused));
                assertEquals(2, plan.count());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void callbackFailureExpiresViewAndReleasesBarrier() {
        var catalog = catalog();
        var empty = ArchetypeSignature.of(catalog, List.of());
        var budget = new MemoryBudget(BYTES);
        var store = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, 4, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        PreparedQuery plan;
        try (store) {
            plan = store.prepareQuery(new QuerySpecification(empty, empty, empty));
            plan.forEachChunk(chunk -> { throw new AssertionError("Unexpected empty chunk callback"); });
            assertThrows(NullPointerException.class, () -> plan.forEachChunk(null));
            long handle = store.tryCreateLocal(add(store, new ArchetypeLayout(empty)));
            var escaped = new AtomicReference<QueryChunk>();
            var failure = new IllegalArgumentException("Injected callback failure");
            assertSame(failure, assertThrows(IllegalArgumentException.class, () -> plan.forEachChunk(view -> {
                escaped.set(view);
                var crossThread = new AtomicReference<Throwable>();
                var thread = new Thread(() -> {
                    try {
                        view.size();
                    } catch (Throwable error) {
                        crossThread.set(error);
                    }
                });
                thread.start();
                try {
                    thread.join();
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(error);
                }
                assertInstanceOf(WrongThreadException.class, crossThread.get());
                throw failure;
            })));
            assertThrows(IllegalStateException.class, escaped.get()::size);
            assertTrue(store.destroyLocal(handle));
            plan.forEachChunk(chunk -> { throw new AssertionError("Unexpected empty chunk callback"); });
        }
        assertThrows(IllegalStateException.class, () -> plan.forEachChunk(ignored -> {}));
        assertEquals(0, budget.reservedBytes());
    }
}
