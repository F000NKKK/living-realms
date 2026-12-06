package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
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

final class SequentialSystemExecutorTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final int BYTES = 4096;
    private static final int CAPACITY = 8;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static SystemExecutionPlan plan(ComponentTypeRegistry catalog, SystemDescriptor... descriptors) {
        return SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptors)));
    }

    private static SystemAccess emptyAccess(ComponentTypeRegistry catalog) {
        var empty = ArchetypeSignature.of(catalog, List.of());
        return new SystemAccess(empty, empty);
    }

    private static EcsStorage open(MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog) {
        return EcsStorage.open(budget, backend, BYTES, CAPACITY, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void runsBoundSystemsInWaveOrderAndUpdatesLiveRows() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var data = ArchetypeSignature.of(catalog, List.of(DATA));
            var write = new SystemAccess(empty, data);
            var read = new SystemAccess(data, empty);
            var a = new SystemDescriptor(A, write, Set.of());
            var b = new SystemDescriptor(B, read, Set.of());
            var c = new SystemDescriptor(C, emptyAccess(catalog), Set.of());
            var executionPlan = plan(catalog, b, c, a);
            assertEquals(List.of(List.of(a, c), List.of(b)), executionPlan.waves());
            var budget = new MemoryBudget(BYTES);
            try (var store = open(budget, backend, catalog)) {
                var layout = new ArchetypeLayout(data);
                long handle = store.tryCreateLocal(layout, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var query = store.prepareQuery(new QuerySpecification(data, empty, empty));
                var order = new ArrayList<NamespacedId>();
                var ticks = new ArrayList<Long>();
                var bindings = new HashMap<NamespacedId, EcsSystem>();
                bindings.put(A, (tick, current) -> {
                    assertSame(store, current);
                    order.add(A);
                    ticks.add(tick);
                    query.forEachChunk(chunk -> {
                        for (int row = 0; row < chunk.size(); row++) {
                            chunk.setInt(row, 0, 0, chunk.getInt(row, 0, 0) + 1);
                        }
                    });
                    assertThrows(IllegalStateException.class, () -> current.destroyLocal(handle));
                    assertThrows(IllegalStateException.class, current::close);
                });
                bindings.put(B, (tick, current) -> {
                    order.add(B);
                    ticks.add(tick);
                    assertEquals(order.size() / 3, current.getInt(handle, 0, 0));
                });
                bindings.put(C, (tick, current) -> {
                    order.add(C);
                    ticks.add(tick);
                });
                var executor = new SequentialSystemExecutor(store, executionPlan, bindings);
                bindings.clear();
                assertEquals(3, executor.runTick(0));
                assertEquals(3, executor.runTick(7));
                assertEquals(List.of(A, C, B, A, C, B), order);
                assertEquals(List.of(0L, 0L, 0L, 7L, 7L, 7L), ticks);
                assertEquals(2, store.getInt(handle, 0, 0));
                assertTrue(store.destroyLocal(handle));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void invalidBindingsAndCatalogsRejectBeforeExecution() {
        var catalog = catalog();
        var a = new SystemDescriptor(A, emptyAccess(catalog), Set.of());
        var p = plan(catalog, a);
        var budget = new MemoryBudget(BYTES);
        EcsSystem body = (tick, store) -> { throw new AssertionError("Unexpected system execution"); };
        try (var store = open(budget, MemoryBackend.HEAP, catalog)) {
            assertThrows(NullPointerException.class, () -> new SequentialSystemExecutor(null, p, Map.of()));
            assertThrows(NullPointerException.class, () -> new SequentialSystemExecutor(store, null, Map.of()));
            assertThrows(NullPointerException.class, () -> new SequentialSystemExecutor(store, p, null));
            assertThrows(IllegalArgumentException.class,
                    () -> new SequentialSystemExecutor(store, plan(catalog()), Map.of()));
            assertThrows(IllegalArgumentException.class, () -> new SequentialSystemExecutor(store, p, Map.of()));
            assertThrows(IllegalArgumentException.class,
                    () -> new SequentialSystemExecutor(store, p, Map.of(A, body, B, body)));
            var empty = new SequentialSystemExecutor(store, plan(catalog), Map.of());
            assertEquals(0, empty.runTick(0));
            assertThrows(IllegalArgumentException.class, () -> empty.runTick(-1));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void failureStopsSuffixAndReleasesSharedExecutionBarrier() throws InterruptedException {
        var catalog = catalog();
        var access = emptyAccess(catalog);
        var a = new SystemDescriptor(A, access, Set.of());
        var b = new SystemDescriptor(B, access, Set.of(A));
        var budget = new MemoryBudget(BYTES);
        var store = open(budget, MemoryBackend.HEAP, catalog);
        var order = new ArrayList<NamespacedId>();
        var fail = new AtomicBoolean(true);
        var problem = new IllegalArgumentException("Injected system failure");
        var nested = new SequentialSystemExecutor(store, plan(catalog), Map.of());
        var executor = new SequentialSystemExecutor(store, plan(catalog, a, b), Map.of(
                A, (tick, current) -> {
                    order.add(A);
                    assertThrows(IllegalStateException.class, () -> nested.runTick(tick));
                    if (fail.getAndSet(false)) {
                        throw problem;
                    }
                },
                B, (tick, current) -> order.add(B)));
        try (store) {
            assertSame(problem, assertThrows(IllegalArgumentException.class, () -> executor.runTick(1)));
            assertEquals(List.of(A), order);
            assertEquals(0, nested.runTick(1));
            assertEquals(2, executor.runTick(2));
            assertEquals(List.of(A, A, B), order);
            var empty = ArchetypeSignature.of(catalog, List.of());
            store.tryCreateLocal(new ArchetypeLayout(empty), 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            store.prepareQuery(new QuerySpecification(empty, empty, empty)).forEachChunk(chunk ->
                    assertThrows(IllegalStateException.class, () -> nested.runTick(3)));
            var error = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try {
                    executor.runTick(3);
                } catch (Throwable failure) {
                    error.set(failure);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(WrongThreadException.class, error.get());
            assertEquals(List.of(A, A, B), order);
        }
        assertThrows(IllegalStateException.class, () -> executor.runTick(4));
        assertEquals(0, budget.reservedBytes());
    }
}
