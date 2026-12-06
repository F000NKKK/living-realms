package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PartitionLifecycleTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final int DIRECTORY_BYTES = 128;
    private static final int REGISTRY_BYTES = 512;
    private static final int TOTAL = 1024;
    private static final int CAPACITY = 4;

    private static PartitionRef register(PartitionRegistry registry, NamespacedId id) {
        return registry.register(id).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog) {
        return registry.openStorage(ref, budget, backend, REGISTRY_BYTES, CAPACITY, catalog, TOTAL)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void drainingStopsAdmissionButPreservesOutgoingRoutesUntilEmptyClosure() throws InterruptedException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(DIRECTORY_BYTES + 2L * TOTAL);
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            var empty = ArchetypeSignature.of(catalog, List.of());
            var layout = new ArchetypeLayout(empty);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = register(registry, A);
                var b = register(registry, B);
                assertEquals(some(PartitionState.REGISTERED), registry.state(a));
                assertFalse(registry.beginDrain(a));
                var source = open(registry, a, budget, backend, catalog);
                var destination = open(registry, b, budget, backend, catalog);
                assertEquals(some(PartitionState.ACTIVE), registry.state(a));
                var descriptor = new SystemDescriptor(A, new SystemAccess(empty, empty), Set.of());
                var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
                var executor = new SequentialSystemExecutor(source, plan, Map.of(A,
                        (tick, current) -> assertThrows(IllegalStateException.class, () -> registry.beginDrain(a))));
                assertEquals(1, executor.runTick(0));
                assertEquals(some(PartitionState.ACTIVE), registry.state(a));
                int chunk = source.addChunk(layout, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                long handle = source.tryCreateLocal(chunk);
                var entity = source.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
                long other = destination.tryCreateLocal(layout, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var incoming = destination.referenceLocal(other).unwrapOrElse(() -> { throw new AssertionError(); });
                assertTrue(registry.beginDrain(a));
                assertTrue(registry.beginDrain(a));
                assertEquals(some(PartitionState.DRAINING), registry.state(a));
                assertEquals(some(a), registry.route(entity));
                assertThrows(IllegalStateException.class, () -> source.tryCreateLocal(chunk));
                assertThrows(IllegalStateException.class, () -> source.tryCreateLocal(layout, CAPACITY));
                assertThrows(IllegalStateException.class, () -> executor.runTick(1));
                assertEquals(err(PartitionMigrationError.DESTINATION_DRAINING), registry.migrate(incoming, a, CAPACITY));
                assertThrows(IllegalStateException.class, () -> registry.closeStorage(a));
                assertEquals(1, source.size());
                assertEquals(1, destination.size());
                var moved = registry.migrate(entity, b, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(some(b), registry.route(moved));
                assertTrue(registry.route(entity).isNone());
                assertEquals(0, source.size());
                assertTrue(registry.closeStorage(a));
                assertEquals(some(PartitionState.REGISTERED), registry.state(a));
                var replacement = open(registry, a, budget, backend, catalog);
                assertEquals(some(PartitionState.ACTIVE), registry.state(a));
                assertEquals(0, replacement.size());
                assertTrue(registry.closeStorage(a));
                assertTrue(registry.unregister(a));
                assertTrue(registry.state(a).isNone());
                assertFalse(registry.beginDrain(a));
                assertThrows(NullPointerException.class, () -> registry.state(null));
                assertThrows(NullPointerException.class, () -> registry.beginDrain(null));
                for (Runnable operation : List.<Runnable>of(() -> registry.state(b), () -> registry.beginDrain(b))) {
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
                assertTrue(destination.destroyLocal(moved.handle()));
                assertTrue(destination.destroyLocal(other));
                assertTrue(registry.beginDrain(b));
                assertTrue(registry.closeStorage(b));
                assertTrue(registry.unregister(b));
                assertEquals(DIRECTORY_BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
