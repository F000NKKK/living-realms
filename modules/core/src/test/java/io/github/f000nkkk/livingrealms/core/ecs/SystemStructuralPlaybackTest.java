package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SystemStructuralPlaybackTest {

    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final int BYTES = 8192;
    private static final int STORE_BYTES = 2048;
    private static final int COMMAND_BYTES = 256;
    private static final int COMMAND_CAPACITY = 3;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static EcsStorage open(MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog) {
        return EcsStorage.openReclaimable(budget, backend, STORE_BYTES, 8, catalog, BYTES)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static StructuralCommandBuffer commands(MemoryScope scope, EcsStorage store) {
        var arena = scope.allocateArena(COMMAND_BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        return store.allocateCommandBuffer(arena, COMMAND_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SystemExecutionPlan plan(ComponentTypeRegistry catalog, boolean twoSystems) {
        var empty = ArchetypeSignature.of(catalog, List.of());
        var access = new SystemAccess(empty, empty);
        var a = new SystemDescriptor(A, access, Set.of());
        var b = new SystemDescriptor(B, access, Set.of(A));
        return SystemExecutionPlan.build(SystemDependencyGraph.build(catalog,
                twoSystems ? List.of(b, a) : List.of(a)));
    }

    @Test
    void successfulTickPlaysCommandsInSystemOrderAfterEverySystemHasFinished() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var tag = ArchetypeSignature.of(catalog, List.of(TAG));
            var budget = new MemoryBudget(BYTES);
            try (var scope = new MemoryScope(budget, backend); var store = open(budget, backend, catalog)) {
                var buffer = commands(scope, store);
                long handle = store.tryCreateLocal(new ArchetypeLayout(empty), 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var query = store.prepareQuery(new QuerySpecification(tag, empty, empty));
                var executor = new SequentialSystemExecutor(store, plan(catalog, true), Map.of(
                        A, (tick, current) -> {
                            assertEquals(0, buffer.size());
                            assertEquals(0, query.count());
                            assertTrue(buffer.tryAdd(handle, 0, 2));
                            assertThrows(IllegalStateException.class, () -> buffer.flush(1));
                        },
                        B, (tick, current) -> {
                            assertFalse(current.hasComponent(handle, 0));
                            assertEquals(0, query.count());
                            assertTrue(buffer.tryAdd(handle, 0, 2));
                            assertTrue(buffer.tryDestroy(-1L));
                            assertFalse(buffer.tryDestroy(handle));
                        }));
                assertEquals(new SystemTickReport(2, new StructuralCommandReport(1, 1, 1, 0)),
                        executor.runTickWithCommands(1, buffer));
                assertEquals(0, buffer.size());
                assertTrue(store.hasComponent(handle, 0));
                assertEquals(1, query.count());
                assertTrue(store.destroyLocal(handle));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedTickDiscardsOnlyItsCommandsAndCanRunAgain() {
        var catalog = catalog();
        var empty = ArchetypeSignature.of(catalog, List.of());
        var budget = new MemoryBudget(BYTES);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP);
                var store = open(budget, MemoryBackend.HEAP, catalog)) {
            var buffer = commands(scope, store);
            long handle = store.tryCreateLocal(new ArchetypeLayout(empty), 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var failure = new AssertionError("Injected system failure");
            var first = new AtomicBoolean(true);
            var nested = new SequentialSystemExecutor(store, plan(catalog, false),
                    Map.of(A, (tick, current) -> { throw new AssertionError("Nested body ran"); }));
            var executor = new SequentialSystemExecutor(store, plan(catalog, false), Map.of(
                    A, (tick, current) -> {
                        assertTrue(buffer.tryDestroy(handle));
                        assertThrows(IllegalStateException.class, () -> nested.runTickWithCommands(tick, buffer));
                        assertEquals(1, buffer.size());
                        if (first.getAndSet(false)) {
                            throw failure;
                        }
                    }));
            assertTrue(buffer.tryAdd(handle, 0, 2));
            assertThrows(IllegalStateException.class, () -> executor.runTickWithCommands(0, buffer));
            assertEquals(1, buffer.size());
            buffer.clear();
            assertThrows(IllegalArgumentException.class, () -> executor.runTickWithCommands(-1, buffer));
            assertThrows(NullPointerException.class, () -> executor.runTickWithCommands(0, null));
            assertSame(failure, assertThrows(AssertionError.class, () -> executor.runTickWithCommands(1, buffer)));
            assertEquals(0, buffer.size());
            assertTrue(store.isLiveLocal(handle));
            assertEquals(new SystemTickReport(1, new StructuralCommandReport(1, 0, 0, 0)),
                    executor.runTickWithCommands(2, buffer));
            assertFalse(store.isLiveLocal(handle));
            assertEquals(0, buffer.size());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsForeignAndClosedBuffersBeforeRunningSystems() {
        var catalog = catalog();
        var budget = new MemoryBudget(BYTES);
        try (var scope = new MemoryScope(budget, MemoryBackend.NATIVE);
                var store = open(budget, MemoryBackend.NATIVE, catalog);
                var other = open(budget, MemoryBackend.NATIVE, catalog)) {
            var foreign = commands(scope, other);
            var executor = new SequentialSystemExecutor(store, plan(catalog, false), Map.of(
                    A, (tick, current) -> { throw new AssertionError("Invalid buffer ran a system"); }));
            assertThrows(IllegalArgumentException.class, () -> executor.runTickWithCommands(1, foreign));
            var expired = commands(scope, store);
            scope.close();
            assertThrows(IllegalStateException.class, () -> executor.runTickWithCommands(1, expired));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void tickReportValidatesItsContract() {
        var report = new StructuralCommandReport(0, 0, 0, 0);
        var tick = new SystemTickReport(0, report);
        assertEquals(0, tick.systemsCompleted());
        assertSame(report, tick.structural());
        assertThrows(NullPointerException.class, () -> new SystemTickReport(0, null));
        assertThrows(IllegalArgumentException.class, () -> new SystemTickReport(-1, report));
    }
}
