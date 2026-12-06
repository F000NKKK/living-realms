package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParallelResultProvenanceTest {

    private static final long TICK = 7;
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "reduce");
    private static final ParallelTaskKey KEY = new ParallelTaskKey(TICK, SYSTEM, 0);
    private static final Revision NEXT = new Revision(1);
    private static final int TIMEOUT = 10;
    private static final int BYTES = Integer.BYTES;

    private static ParallelIntTask task(Revision revision) {
        return new ParallelIntTask(KEY, revision, (length, read) -> read.applyAsInt(0));
    }

    private static ParallelResultBatch batch(IntSnapshotPublisher publisher, Revision revision) {
        return new ParallelResultBatch(publisher, revision, TICK, List.of(KEY));
    }

    private static void forbidden(List<ParallelIntResult> results) {
        throw new AssertionError("Unexpected merge");
    }

    @Test
    void identicalKeysAndRevisionsDoNotAuthorizeForeignOrReopenedPublishers() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(4L * BYTES);
            var pool = new SystemWorkerPool(1, 4);
            var release = new CountDownLatch(1);
            var started = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var first = new IntSnapshotPublisher(budget, backend, 1);
                var second = new IntSnapshotPublisher(budget, backend, 1);
                var reopened = new IntSnapshotPublisher(budget, backend, 1);
                try {
                    source.set(0, 17);
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED), first.publish(Revision.INITIAL, source));
                    source.set(0, 43);
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED), second.publish(Revision.INITIAL, source));
                    var firstExecutor = new ParallelSnapshotExecutor(first, pool);
                    var secondExecutor = new ParallelSnapshotExecutor(second, pool);
                    var old = batch(first, Revision.INITIAL);
                    var other = batch(second, Revision.INITIAL);
                    pool.execute(() -> {
                        started.countDown();
                        try {
                            assertTrue(release.await(TIMEOUT, TimeUnit.SECONDS));
                        } catch (InterruptedException failure) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(failure);
                        }
                    });
                    assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                    var ownJob = firstExecutor.submitTracked(task(Revision.INITIAL));
                    var foreignJob = secondExecutor.submitTracked(task(Revision.INITIAL));
                    var cancelled = firstExecutor.submitTracked(task(Revision.INITIAL));
                    assertTrue(cancelled.cancel());
                    assertEquals(ParallelResultAdmission.RESULT_UNAVAILABLE, old.admitJob(ownJob));
                    assertEquals(ParallelResultAdmission.RESULT_UNAVAILABLE, old.admitJob(cancelled));
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, old.admitJob(foreignJob));
                    assertEquals(0, old.acceptedCount());
                    assertThrows(NullPointerException.class, () -> old.admitJob(null));
                    var failure = new AtomicReference<Throwable>();
                    var thread = new Thread(() -> {
                        try {
                            old.admitJob(ownJob);
                        } catch (Throwable thrown) {
                            failure.set(thrown);
                        }
                    });
                    thread.start();
                    thread.join();
                    assertInstanceOf(WrongThreadException.class, failure.get());
                    release.countDown();

                    assertTrue(ownJob.future().get(TIMEOUT, TimeUnit.SECONDS).isSome());
                    assertTrue(foreignJob.future().get(TIMEOUT, TimeUnit.SECONDS).isSome());
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, other.admitJob(ownJob));
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, old.admitJob(foreignJob));
                    assertEquals(ParallelResultAdmission.ACCEPTED, old.admitJob(ownJob));
                    assertEquals(ParallelResultAdmission.DUPLICATE, old.admitJob(ownJob));
                    assertEquals(ParallelResultAdmission.ACCEPTED, other.admitJob(foreignJob));
                    assertEquals(ParallelMergeStatus.MERGED, other.merge(values ->
                            assertEquals(43, values.getFirst().value())));
                    assertEquals(ParallelMergeStatus.ALREADY_MERGED, other.merge(ParallelResultProvenanceTest::forbidden));

                    var missing = firstExecutor.submitTracked(task(NEXT));
                    assertTrue(missing.future().get(TIMEOUT, TimeUnit.SECONDS).isNone());
                    assertEquals(ParallelResultAdmission.RESULT_UNAVAILABLE, old.admitJob(missing));
                    var failed = firstExecutor.submitTracked(new ParallelIntTask(KEY, Revision.INITIAL,
                            (length, read) -> { throw new IllegalStateException("Injected failure"); }));
                    assertThrows(ExecutionException.class, () -> failed.future().get(TIMEOUT, TimeUnit.SECONDS));
                    assertEquals(ParallelResultAdmission.RESULT_UNAVAILABLE, old.admitJob(failed));

                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED), first.publish(NEXT, source));
                    assertEquals(ParallelResultAdmission.STALE_REVISION, old.admitJob(ownJob));
                    assertEquals(ParallelMergeStatus.STALE_REVISION, old.merge(ParallelResultProvenanceTest::forbidden));
                    first.retire();
                    assertEquals(2, first.reclaimReady());
                    assertTrue(first.isDrained());
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED), reopened.publish(Revision.INITIAL, source));
                    var fresh = batch(reopened, Revision.INITIAL);
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, fresh.admitJob(ownJob));
                    assertEquals(ParallelMergeStatus.INCOMPLETE, fresh.merge(ParallelResultProvenanceTest::forbidden));
                    var freshJob = new ParallelSnapshotExecutor(reopened, pool).submitTracked(task(Revision.INITIAL));
                    assertTrue(freshJob.future().get(TIMEOUT, TimeUnit.SECONDS).isSome());
                    assertEquals(ParallelResultAdmission.ACCEPTED, fresh.admitJob(freshJob));
                    assertEquals(ParallelMergeStatus.MERGED, fresh.merge(values ->
                            assertEquals(43, values.getFirst().value())));
                } finally {
                    release.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                    for (var publisher : List.of(first, second, reopened)) {
                        publisher.retire();
                        publisher.reclaimReady();
                        assertTrue(publisher.isDrained());
                    }
                }
                assertEquals(BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
