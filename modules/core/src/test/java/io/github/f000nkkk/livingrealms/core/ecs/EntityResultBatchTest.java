package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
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

final class EntityResultBatchTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "reduce");
    private static final NamespacedId PARTITION = new NamespacedId("livingrealms", "partition");
    private static final ParallelTaskKey A = new ParallelTaskKey(0, SYSTEM, 0);
    private static final ParallelTaskKey B = new ParallelTaskKey(0, SYSTEM, 1);
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 1024;
    private static final int STORE_LIMIT = 4096;
    private static final int CAPACITY = 2;
    private static final int TIMEOUT = 10;
    private static final Revision NEXT = new Revision(1);

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static EntityRef create(EcsStorage store, ArchetypeLayout layout, List<EntityRef> cleanup) {
        long handle = store.tryCreateLocal(layout, CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var ref = store.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
        cleanup.add(ref);
        return ref;
    }

    private static ParallelSnapshotJob submit(PartitionBackground background, ParallelTaskKey key)
            throws Exception {
        var job = background.jobs().trySubmit(new ParallelIntTask(key, Revision.INITIAL,
                (length, read) -> read.applyAsInt(0) + key.partition()))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(job.future().get(TIMEOUT, TimeUnit.SECONDS).isSome());
        return job;
    }

    private static void forbidden(List<EntityResultBatch.EntityResult> values) {
        throw new AssertionError("Unexpected entity merge");
    }

    @Test
    void validatesAllGenerationsBeforeApplyingAndPreservesImmutableBindings() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var memory = new MemoryBudget(DIRECTORY_BYTES + STORE_LIMIT + 3L * Integer.BYTES);
            var pool = new SystemWorkerPool(CAPACITY, CAPACITY);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 1, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var partition = registry.register(PARTITION)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var catalog = catalog();
                var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
                var store = registry.openStorage(partition, memory, backend, STORE_BYTES, CAPACITY,
                        catalog, STORE_LIMIT).unwrapOrElse(error -> { throw new AssertionError(error); });
                var cleanup = new ArrayList<EntityRef>();
                try {
                    assertThrows(IllegalStateException.class,
                            () -> store.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of()));
                    var background = registry.openBackground(partition, memory, backend, 1, pool, CAPACITY);
                    source.set(0, 40);
                    assertTrue(background.publisher().publish(Revision.INITIAL, source).isOk());
                    var first = create(store, layout, cleanup);
                    var second = create(store, layout, cleanup);
                    var foreign = new EntityRef(UUID.randomUUID(), first.handle());
                    assertThrows(IllegalArgumentException.class, () ->
                            store.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of(A, foreign)));
                    assertThrows(NullPointerException.class, () ->
                            store.prepareEntityResultBatch(Revision.INITIAL, 0, null));
                    assertThrows(IllegalArgumentException.class, () ->
                            store.prepareEntityResultBatch(Revision.INITIAL, 1, Map.of(A, first)));
                    var bindings = new HashMap<>(Map.of(A, first, B, second));
                    var batch = store.prepareEntityResultBatch(Revision.INITIAL, 0, bindings);
                    var valid = store.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of(A, first));
                    var ordered = store.prepareEntityResultBatch(Revision.INITIAL, 0, bindings);
                    var stale = store.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of(A, first));
                    var empty = store.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of());
                    bindings.clear();
                    assertEquals(ParallelMergeStatus.MERGED, empty.merge(values -> assertTrue(values.isEmpty())));
                    assertEquals(ParallelMergeStatus.INCOMPLETE, batch.merge(EntityResultBatchTest::forbidden));
                    assertThrows(NullPointerException.class, () -> batch.merge(null));
                    var a = submit(background, A);
                    var b = submit(background, B);
                    assertEquals(ParallelResultAdmission.ACCEPTED, batch.admitJob(b));
                    assertEquals(ParallelResultAdmission.ACCEPTED, batch.admitJob(a));
                    assertEquals(ParallelResultAdmission.ACCEPTED, valid.admitJob(a));
                    assertEquals(ParallelResultAdmission.DUPLICATE, valid.admitJob(a));
                    assertEquals(ParallelResultAdmission.ACCEPTED, ordered.admitJob(b));
                    assertEquals(ParallelResultAdmission.ACCEPTED, ordered.admitJob(a));
                    assertEquals(ParallelResultAdmission.ACCEPTED, stale.admitJob(a));
                    var value = new ParallelIntResult(A, Revision.INITIAL, 40);
                    assertThrows(NullPointerException.class, () -> new EntityResultBatch.EntityResult(null, value));
                    assertThrows(NullPointerException.class, () -> new EntityResultBatch.EntityResult(first, null));
                    assertEquals(ParallelMergeStatus.MERGED, ordered.merge(values -> assertEquals(List.of(
                            new EntityResultBatch.EntityResult(first, value),
                            new EntityResultBatch.EntityResult(second, new ParallelIntResult(B, Revision.INITIAL, 41))),
                            values)));
                    var wrongThread = new AtomicReference<Throwable>();
                    var thread = new Thread(() -> {
                        try {
                            batch.merge(EntityResultBatchTest::forbidden);
                        } catch (Throwable failure) {
                            wrongThread.set(failure);
                        }
                    });
                    thread.start();
                    thread.join();
                    assertInstanceOf(WrongThreadException.class, wrongThread.get());
                    assertTrue(store.destroyLocal(second.handle()));
                    var replacement = create(store, layout, cleanup);
                    assertEquals((int) second.handle(), (int) replacement.handle());
                    assertNotEquals(second, replacement);
                    assertFalse(store.isLive(second));
                    store.setInt(replacement.handle(), 0, 0, 99);
                    assertThrows(IllegalArgumentException.class, () ->
                            store.prepareEntityResultBatch(Revision.INITIAL, 0, Map.of(B, second)));
                    assertEquals(ParallelMergeStatus.TARGET_UNAVAILABLE, batch.merge(EntityResultBatchTest::forbidden));
                    assertEquals(0, store.getInt(first.handle(), 0, 0));
                    assertEquals(99, store.getInt(replacement.handle(), 0, 0));
                    assertEquals(ParallelMergeStatus.MERGED, valid.merge(values -> {
                        assertEquals(List.of(new EntityResultBatch.EntityResult(first, value)), values);
                        assertThrows(UnsupportedOperationException.class, values::clear);
                        var target = values.getFirst();
                        store.setInt(target.entity().handle(), 0, 0, (int) target.result().value());
                    }));
                    assertEquals(40, store.getInt(first.handle(), 0, 0));
                    assertEquals(ParallelMergeStatus.ALREADY_MERGED, valid.merge(EntityResultBatchTest::forbidden));
                    assertTrue(background.publisher().publish(NEXT, source).isOk());
                    assertEquals(ParallelMergeStatus.STALE_REVISION, stale.merge(EntityResultBatchTest::forbidden));
                    assertTrue(registry.beginDrain(partition));
                    assertThrows(IllegalStateException.class, () ->
                            store.prepareEntityResultBatch(NEXT, 0, Map.of()));
                } finally {
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                    assertTrue(registry.beginDrain(partition));
                    assertTrue(registry.pollDrain(partition));
                    for (var ref : cleanup) {
                        if (store.isLive(ref)) {
                            assertTrue(store.destroyLocal(ref.handle()));
                        }
                    }
                    assertTrue(registry.closeStorage(partition));
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, memory.reservedBytes());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
