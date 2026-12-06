package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PartitionOwnershipTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final int DIRECTORY_BYTES = 128;
    private static final int REGISTRY_BYTES = 512;
    private static final int ENTITY_CAPACITY = 4;
    private static final int PARTITION_BYTES = REGISTRY_BYTES + 64;
    private static final int ROOT_BYTES = DIRECTORY_BYTES + 2 * REGISTRY_BYTES + 64;

    private static PartitionRef register(PartitionRegistry registry, NamespacedId id) {
        return registry.register(id).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog, long limit) {
        return registry.openStorage(ref, budget, backend, REGISTRY_BYTES, ENTITY_CAPACITY, catalog, limit)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void partitionsHaveIndependentStoresAndHierarchicalMemoryAdmission() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ROOT_BYTES);
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 3)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = register(registry, A);
                var b = register(registry, B);
                var c = register(registry, C);
                assertTrue(registry.storage(a).isNone());
                assertFalse(registry.closeStorage(a));
                assertTrue(registry.openStorage(a, budget, backend, REGISTRY_BYTES, ENTITY_CAPACITY,
                        catalog, REGISTRY_BYTES - 1).isErr());
                assertTrue(registry.storage(a).isNone());
                assertEquals(DIRECTORY_BYTES, budget.reservedBytes());
                var first = open(registry, a, budget, backend, catalog, REGISTRY_BYTES);
                var second = open(registry, b, budget, backend, catalog, PARTITION_BYTES);
                try {
                    assertSame(first, registry.storage(a).unwrapOrElse(() -> { throw new AssertionError(); }));
                    assertSame(second, registry.storage(b).unwrapOrElse(() -> { throw new AssertionError(); }));
                    assertThrows(IllegalStateException.class, () -> open(registry, a, budget, backend, catalog, PARTITION_BYTES));
                    assertThrows(IllegalStateException.class, () -> registry.unregister(a));
                    assertTrue(registry.openStorage(c, budget, backend, REGISTRY_BYTES, ENTITY_CAPACITY,
                            catalog, PARTITION_BYTES).isErr());
                    assertTrue(registry.storage(c).isNone());
                    assertEquals(DIRECTORY_BYTES + 2L * REGISTRY_BYTES, budget.reservedBytes());
                    assertTrue(first.tryCreateLocal(layout, ENTITY_CAPACITY).isErr());
                    assertEquals(0, first.size());
                    long handle = second.tryCreateLocal(layout, ENTITY_CAPACITY)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertTrue(second.isLiveLocal(handle));
                    assertFalse(first.isLiveLocal(handle));
                    assertEquals(0, first.size());
                    assertEquals(1, second.size());
                    assertThrows(IllegalStateException.class, () -> registry.closeStorage(b));
                    assertSame(second, registry.storage(b).unwrapOrElse(() -> { throw new AssertionError(); }));
                    assertTrue(second.destroyLocal(handle));
                } finally {
                    assertTrue(registry.closeStorage(a));
                    assertTrue(registry.closeStorage(b));
                }
                assertEquals(DIRECTORY_BYTES, budget.reservedBytes());
                assertThrows(IllegalStateException.class, first::size);
                assertThrows(IllegalStateException.class, second::size);
                assertFalse(registry.closeStorage(a));
                assertTrue(registry.unregister(a));
                var replacement = register(registry, A);
                assertTrue(registry.storage(a).isNone());
                assertFalse(registry.closeStorage(a));
                assertThrows(IllegalArgumentException.class,
                        () -> open(registry, a, budget, backend, catalog, PARTITION_BYTES));
                open(registry, replacement, budget, backend, catalog, PARTITION_BYTES);
                assertTrue(registry.closeStorage(replacement));
                assertTrue(registry.unregister(replacement));
                assertTrue(registry.unregister(b));
                assertTrue(registry.unregister(c));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void ownershipRejectsForeignReferencesThreadsAndActiveSystemClosure() throws InterruptedException {
        var budget = new MemoryBudget(ROOT_BYTES);
        var backend = MemoryBackend.HEAP;
        var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
        try (var scope = new MemoryScope(budget, backend)) {
            var arena = scope.allocateArena(DIRECTORY_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var registry = PartitionRegistry.allocate(arena, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var other = PartitionRegistry.allocate(arena, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var ref = register(registry, A);
            var foreign = register(other, A);
            assertTrue(registry.storage(foreign).isNone());
            assertFalse(registry.closeStorage(foreign));
            assertThrows(IllegalArgumentException.class,
                    () -> open(registry, foreign, budget, backend, catalog, PARTITION_BYTES));
            assertThrows(NullPointerException.class, () -> registry.storage(null));
            assertThrows(NullPointerException.class, () -> registry.closeStorage(null));
            var store = open(registry, ref, budget, backend, catalog, PARTITION_BYTES);
            try {
                for (Runnable operation : List.<Runnable>of(
                        () -> registry.storage(ref), () -> registry.closeStorage(ref),
                        () -> open(registry, ref, budget, backend, catalog, PARTITION_BYTES), store::size)) {
                    var failure = new AtomicReference<Throwable>();
                    var thread = new Thread(() -> {
                        try {
                            operation.run();
                        } catch (Throwable thrown) {
                            failure.set(thrown);
                        }
                    });
                    thread.start();
                    thread.join();
                    assertInstanceOf(WrongThreadException.class, failure.get());
                }
                var empty = ArchetypeSignature.of(catalog, List.of());
                var descriptor = new SystemDescriptor(A, new SystemAccess(empty, empty), java.util.Set.of());
                var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
                var executor = new SequentialSystemExecutor(store, plan, java.util.Map.of(A,
                        (tick, current) -> assertThrows(IllegalStateException.class,
                                () -> registry.closeStorage(ref))));
                assertEquals(1, executor.runTick(0));
                assertSame(store, registry.storage(ref).unwrapOrElse(() -> { throw new AssertionError(); }));
            } finally {
                assertTrue(registry.closeStorage(ref));
            }
            assertTrue(registry.unregister(ref));
            assertTrue(other.unregister(foreign));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
