package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end acceptance of the owner-local partition lifecycle under a bounded root budget. */
final class PartitionLifecycleValidationTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "update");
    private static final int DIRECTORY_BYTES = 256;
    private static final int REGISTRY_BYTES = 1024;
    private static final int STORE_LIMIT = 4096;
    private static final int ENTITY_CAPACITY = 4;
    private static final int CHUNK_CAPACITY = 2;
    private static final int SOURCE_ENTITIES = 2;
    private static final int JOB_CAPACITY = 1;
    private static final int TIMEOUT_SECONDS = 10;
    private static final int VALUE = 17;
    private static final int FIELD = 0;
    private static final int COMPONENT = 0;
    private static final long ROOT_BYTES = DIRECTORY_BYTES + 2L * STORE_LIMIT + 2L * Integer.BYTES;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref,
            MemoryBudget memory, MemoryBackend backend, ComponentTypeRegistry catalog) {
        return registry.openStorage(ref, memory, backend, REGISTRY_BYTES, ENTITY_CAPACITY, catalog, STORE_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EntityRef create(EcsStorage store, ArchetypeLayout layout, int value) {
        long handle = store.tryCreateLocal(layout, CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        store.setInt(handle, COMPONENT, FIELD, value);
        return store.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
    }

    private static SequentialSystemExecutor executor(EcsStorage store, ComponentTypeRegistry catalog) {
        var data = ArchetypeSignature.of(catalog, List.of(DATA));
        var empty = ArchetypeSignature.of(catalog, List.of());
        var query = store.prepareQuery(new QuerySpecification(data, empty, empty));
        var descriptor = new SystemDescriptor(SYSTEM, new SystemAccess(data, data), Set.of());
        var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
        return new SequentialSystemExecutor(store, plan, Map.of(SYSTEM, (tick, current) ->
                query.forEachChunk(chunk -> {
                    for (int row = 0; row < chunk.size(); row++) {
                        chunk.setInt(row, COMPONENT, FIELD, chunk.getInt(row, COMPONENT, FIELD) + 1);
                    }
                })));
    }

    private static void awaitExit(ParallelSnapshotJob job) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        assertTrue(job.isQuiescent());
    }

    @Test
    void evacuateDrainReclaimAndReplaceWithoutLosingEntitiesOrReservations() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var memory = new MemoryBudget(ROOT_BYTES);
            var pool = new SystemWorkerPool(1, 2);
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 3, JOB_CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = registry.register(A).unwrapOrElse(error -> { throw new AssertionError(error); });
                var b = registry.register(B).unwrapOrElse(error -> { throw new AssertionError(error); });
                var c = registry.register(C).unwrapOrElse(error -> { throw new AssertionError(error); });
                var initial = new ArrayList<EntityRef>();
                var moved = new ArrayList<EntityRef>();
                EntityRef replacementEntity = null;
                EcsStorage replacementStore = null;
                try {
                    assertEquals(List.of(a, b, c), registry.snapshot());
                    assertEquals(some(PartitionState.REGISTERED), registry.state(a));
                    long emptyMemory = memory.reservedBytes();
                    assertTrue(registry.openStorage(a, memory, backend, REGISTRY_BYTES, ENTITY_CAPACITY,
                            catalog, REGISTRY_BYTES - 1).isErr());
                    assertEquals(emptyMemory, memory.reservedBytes());
                    assertEquals(some(PartitionState.REGISTERED), registry.state(a));
                    var first = open(registry, a, memory, backend, catalog);
                    var second = open(registry, b, memory, backend, catalog);
                    var firstExecutor = executor(first, catalog);
                    var secondExecutor = executor(second, catalog);
                    var background = registry.openBackground(a, memory, backend, 1, pool, JOB_CAPACITY);
                    for (int index = 0; index < SOURCE_ENTITIES; index++) {
                        initial.add(create(first, layout, VALUE + index));
                    }
                    assertEquals(1, firstExecutor.runTick(0));
                    source.set(0, first.getInt(initial.getFirst().handle(), COMPONENT, FIELD));
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                            background.publisher().publish(Revision.INITIAL, source));
                    var key = new ParallelTaskKey(0, SYSTEM, 0);
                    var task = new ParallelIntTask(key, Revision.INITIAL, (length, read) -> read.applyAsInt(0));
                    var batch = first.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of(key, initial.getFirst()));
                    try (var lease = background.publisher().tryBorrow()
                            .unwrapOrElse(() -> { throw new AssertionError(); })) {
                        var job = registry.dispatchBackground(List.of(new PartitionWorkDistributor.Offer(a, task)), 1)
                                .getFirst().outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
                        assertEquals(VALUE + 1L, job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                .unwrapOrElse(() -> { throw new AssertionError(); }).value());
                        awaitExit(job);
                        assertEquals(ParallelResultAdmission.ACCEPTED, batch.admitJob(job));
                        assertTrue(registry.beginDrain(a));
                        assertEquals(some(PartitionState.DRAINING), registry.state(a));
                        assertThrows(IllegalStateException.class, () -> firstExecutor.runTick(1));
                        assertThrows(IllegalStateException.class, () -> first.tryCreateLocal(layout, CHUNK_CAPACITY));
                        assertEquals(err(ParallelJobRejection.CLOSED), background.jobs().trySubmit(task));
                        assertEquals(ParallelMergeStatus.STALE_REVISION, batch.merge(values -> {
                            throw new AssertionError("Retired batch applied");
                        }));
                        assertThrows(IllegalStateException.class, () -> registry.closeStorage(a));
                        for (var entity : initial) {
                            var migrated = registry.migrate(entity, b, CHUNK_CAPACITY)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            moved.add(migrated);
                            assertTrue(registry.route(entity).isNone());
                            assertEquals(some(b), registry.route(migrated));
                        }
                        assertEquals(0, first.size());
                        assertEquals(SOURCE_ENTITIES, second.size());
                        assertFalse(registry.pollDrain(a));
                        assertEquals(0, registry.backgroundActiveCount());
                        assertThrows(IllegalStateException.class, () -> registry.closeStorage(a));
                        assertEquals(VALUE + 1, lease.lease().get(0));
                        assertEquals(1, secondExecutor.runTick(1));
                        for (int index = 0; index < moved.size(); index++) {
                            assertEquals(VALUE + index + 2, second.getInt(moved.get(index).handle(), COMPONENT, FIELD));
                        }
                    }
                    assertTrue(registry.pollDrain(a));
                    long beforeClose = memory.reservedBytes();
                    assertTrue(registry.closeStorage(a));
                    assertTrue(memory.reservedBytes() < beforeClose);
                    assertEquals(some(PartitionState.REGISTERED), registry.state(a));
                    assertTrue(registry.unregister(a));
                    assertTrue(registry.state(a).isNone());
                    var replacement = registry.register(A).unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertNotEquals(a, replacement);
                    assertFalse(registry.closeStorage(a));
                    assertThrows(IllegalArgumentException.class, () -> open(registry, a, memory, backend, catalog));
                    replacementStore = open(registry, replacement, memory, backend, catalog);
                    replacementEntity = create(replacementStore, layout, VALUE);
                    assertTrue(registry.route(initial.getFirst()).isNone());
                    assertEquals(some(replacement), registry.route(replacementEntity));
                    assertEquals(List.of(replacement, b, c), registry.snapshot());
                    assertTrue(registry.unregister(c));
                    assertFalse(pool.isTerminated());
                } finally {
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    if (replacementEntity != null) {
                        assertTrue(replacementStore.destroyLocal(replacementEntity.handle()));
                    }
                    for (var ref : initial) {
                        registry.route(ref).match(partition -> {
                            var store = registry.storage(partition).unwrapOrElse(() -> { throw new AssertionError(); });
                            assertTrue(store.destroyLocal(ref.handle()));
                            return true;
                        }, () -> false);
                    }
                    for (var ref : moved) {
                        registry.route(ref).match(partition -> {
                            var store = registry.storage(partition).unwrapOrElse(() -> { throw new AssertionError(); });
                            assertTrue(store.destroyLocal(ref.handle()));
                            return true;
                        }, () -> false);
                    }
                    for (var ref : registry.snapshot()) {
                        if (registry.storage(ref).isSome()) {
                            assertTrue(registry.beginDrain(ref));
                            assertTrue(registry.pollDrain(ref));
                            assertTrue(registry.closeStorage(ref));
                        }
                        assertTrue(registry.unregister(ref));
                    }
                }
                assertEquals(0, registry.size());
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, memory.reservedBytes());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
