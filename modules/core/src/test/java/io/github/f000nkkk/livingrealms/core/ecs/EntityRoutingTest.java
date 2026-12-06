package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.UUID;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class EntityRoutingTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final int DIRECTORY_BYTES = 128;
    private static final int REGISTRY_BYTES = 512;
    private static final int ENTITY_CAPACITY = 4;
    private static final int PARTITION_BYTES = REGISTRY_BYTES + 128;
    private static final int ROOT_BYTES = DIRECTORY_BYTES + 3 * PARTITION_BYTES;

    private static PartitionRef register(PartitionRegistry registry, NamespacedId name) {
        return registry.register(name).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog) {
        return registry.openStorage(ref, budget, backend, REGISTRY_BYTES, ENTITY_CAPACITY, catalog, PARTITION_BYTES)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EntityRef create(EcsStorage store, ArchetypeLayout layout) {
        long handle = store.tryCreateLocal(layout, ENTITY_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        return store.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
    }

    @Test
    void routesDisambiguateEqualHandlesAndInvalidateDestroyedOrReopenedStores() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ROOT_BYTES);
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = register(registry, A);
                var b = register(registry, B);
                var first = open(registry, a, budget, backend, catalog);
                var second = open(registry, b, budget, backend, catalog);
                var one = create(first, layout);
                var two = create(second, layout);
                assertEquals(one.handle(), two.handle());
                assertNotEquals(one.registryId(), two.registryId());
                assertEquals(one.registryId(), first.registryId());
                assertEquals(a, registry.route(one).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertEquals(b, registry.route(two).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertTrue(first.isLive(one));
                assertFalse(first.isLive(two));
                assertTrue(second.isLive(two));
                assertTrue(registry.route(new EntityRef(UUID.randomUUID(), one.handle())).isNone());
                assertTrue(first.referenceLocal(-1).isNone());
                assertTrue(first.destroyLocal(one.handle()));
                assertFalse(first.isLive(one));
                assertTrue(first.referenceLocal(one.handle()).isNone());
                assertTrue(registry.route(one).isNone());
                var reused = create(first, layout);
                assertEquals((int) one.handle(), (int) reused.handle());
                assertNotEquals(one.handle(), reused.handle());
                assertTrue(registry.route(one).isNone());
                assertEquals(a, registry.route(reused).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertTrue(first.destroyLocal(reused.handle()));
                assertTrue(registry.closeStorage(a));
                assertTrue(registry.route(reused).isNone());
                assertThrows(IllegalStateException.class, first::registryId);
                assertThrows(IllegalStateException.class, () -> first.referenceLocal(one.handle()));
                var reopened = open(registry, a, budget, backend, catalog);
                var replacement = create(reopened, layout);
                assertEquals(one.handle(), replacement.handle());
                assertNotEquals(one.registryId(), replacement.registryId());
                assertTrue(registry.route(one).isNone());
                assertTrue(registry.route(reused).isNone());
                assertEquals(a, registry.route(replacement).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertEquals(b, registry.route(two).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertTrue(reopened.destroyLocal(replacement.handle()));
                assertTrue(second.destroyLocal(two.handle()));
                assertTrue(registry.closeStorage(a));
                assertTrue(registry.closeStorage(b));
                assertTrue(registry.unregister(a));
                assertTrue(registry.unregister(b));
                assertTrue(registry.route(replacement).isNone());
                assertTrue(registry.route(two).isNone());
                assertEquals(DIRECTORY_BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectsForeignThreadsAndNullReferences() throws InterruptedException {
        var budget = new MemoryBudget(ROOT_BYTES);
        var backend = MemoryBackend.HEAP;
        var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
        var scope = new MemoryScope(budget, backend);
        try (scope) {
            var arena = scope.allocateArena(DIRECTORY_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var registry = PartitionRegistry.allocate(arena, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var partition = register(registry, A);
            var store = open(registry, partition, budget, backend, catalog);
            var entity = create(store, layout);
            assertThrows(NullPointerException.class, () -> registry.route(null));
            assertThrows(NullPointerException.class, () -> store.isLive(null));
            for (Runnable operation : List.<Runnable>of(() -> registry.route(entity),
                    () -> store.referenceLocal(entity.handle()), () -> store.isLive(entity), store::registryId)) {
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
            assertTrue(store.destroyLocal(entity.handle()));
            assertTrue(registry.closeStorage(partition));
            assertTrue(registry.unregister(partition));
            scope.close();
            assertThrows(IllegalStateException.class, () -> registry.route(entity));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
