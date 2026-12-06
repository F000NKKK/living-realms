package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end worker/lease/admission/merge model, outside the focused mutation suite. */
final class ParallelExecutionValidationTest {

    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "partition_sum");
    private static final int PARTITIONS = 4;
    private static final int LENGTH = 128;
    private static final int BYTES = LENGTH * Integer.BYTES;
    private static final int ROUNDS = 24;
    private static final int STALE_INTERVAL = 4;
    private static final long SEED = 20261206L;
    private static final int TIMEOUT_SECONDS = 10;

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("Worker gate timed out");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static ParallelSnapshotJob submit(ParallelJobTracker tracker, ParallelIntTask task) {
        return tracker.trySubmit(task).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static ParallelIntResult result(ParallelSnapshotJob job) throws Exception {
        return job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .unwrapOrElse(() -> { throw new AssertionError("Expected a matching snapshot"); });
    }

    private static void reapAll(ParallelJobTracker tracker, int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        int reaped = 0;
        while (reaped < expected && System.nanoTime() - deadline < 0) {
            reaped += tracker.reapQuiescent();
            if (reaped < expected) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
        }
        assertEquals(expected, reaped);
        assertEquals(0, tracker.activeCount());
    }

    @Test
    void partitionedExecutionMatchesSerialOracleAcrossRevisionsAndArrivalOrders() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var random = new Random(SEED);
            var budget = new MemoryBudget(3L * BYTES);
            var pool = new SystemWorkerPool(PARTITIONS, PARTITIONS);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var tracker = new ParallelJobTracker(new ParallelSnapshotExecutor(publisher, pool), PARTITIONS);
                try {
                    for (int round = 0; round < ROUNDS; round++) {
                        var revision = new Revision(2L * round);
                        var expected = new long[PARTITIONS];
                        for (int i = 0; i < LENGTH; i++) {
                            int value = random.nextInt();
                            source.set(i, value);
                            expected[i / (LENGTH / PARTITIONS)] += value;
                        }
                        assertTrue(publisher.publish(revision, source).isOk());
                        assertEquals(round == 0 ? 0 : 1, publisher.reclaimReady());
                        assertEquals(2L * BYTES, budget.reservedBytes());
                        var keys = new ArrayList<ParallelTaskKey>();
                        for (int partition = 0; partition < PARTITIONS; partition++) {
                            keys.add(new ParallelTaskKey(round, SYSTEM, partition));
                        }
                        var registration = new ArrayList<>(keys);
                        Collections.shuffle(registration, random);
                        var batch = new ParallelResultBatch(publisher, revision, round, registration);
                        var started = new CountDownLatch(PARTITIONS);
                        var release = new CountDownLatch(1);
                        var jobs = new ArrayList<ParallelSnapshotJob>();
                        try {
                            for (var key : registration) {
                                int start = key.partition() * (LENGTH / PARTITIONS);
                                int end = start + LENGTH / PARTITIONS;
                                jobs.add(submit(tracker, new ParallelIntTask(key, revision, (length, read) -> {
                                    started.countDown();
                                    await(release);
                                    assertEquals(LENGTH, length);
                                    long sum = 0;
                                    for (int index = start; index < end; index++) {
                                        sum += read.applyAsInt(index);
                                    }
                                    return sum;
                                })));
                            }
                            await(started);
                            assertEquals(PARTITIONS, tracker.activeCount());
                            assertEquals(ParallelMergeStatus.INCOMPLETE, batch.merge(values -> {
                                throw new AssertionError("Incomplete batch merged");
                            }));
                        } finally {
                            release.countDown();
                        }
                        Collections.shuffle(jobs, random);
                        for (var job : jobs) {
                            var value = result(job);
                            assertEquals(expected[value.key().partition()], value.value());
                            assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(value));
                            assertEquals(ParallelResultAdmission.DUPLICATE, batch.admit(value));
                        }
                        reapAll(tracker, PARTITIONS);
                        assertTrue(batch.isComplete());
                        if (round % STALE_INTERVAL == 0) {
                            source.set(0, random.nextInt());
                            assertTrue(publisher.publish(new Revision(revision.value() + 1), source).isOk());
                            assertEquals(1, publisher.reclaimReady());
                            assertEquals(ParallelMergeStatus.STALE_REVISION, batch.merge(values -> {
                                throw new AssertionError("Superseded batch merged");
                            }));
                        } else {
                            assertEquals(ParallelMergeStatus.MERGED, batch.merge(values -> {
                                assertEquals(keys, values.stream().map(ParallelIntResult::key).toList());
                                long serial = 0;
                                long parallel = 0;
                                for (int partition = 0; partition < PARTITIONS; partition++) {
                                    serial += expected[partition];
                                    parallel += values.get(partition).value();
                                }
                                assertEquals(serial, parallel);
                            }));
                            assertEquals(ParallelMergeStatus.ALREADY_MERGED, batch.merge(values -> {
                                throw new AssertionError("Batch replayed");
                            }));
                        }
                        assertEquals(2L * BYTES, budget.reservedBytes());
                    }
                } finally {
                    tracker.stop();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    tracker.reapQuiescent();
                    publisher.retire();
                    publisher.reclaimReady();
                }
                assertTrue(tracker.isDrained());
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void replacementBatchCanMergeWhileCancelledWorkerStillBorrowsOldSnapshot() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(3L * BYTES);
            var pool = new SystemWorkerPool(2, 2);
            var started = new CountDownLatch(1);
            var interrupted = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var tracker = new ParallelJobTracker(new ParallelSnapshotExecutor(publisher, pool), 3);
                var oldKey = new ParallelTaskKey(0, SYSTEM, 0);
                var oldSlowKey = new ParallelTaskKey(0, SYSTEM, 1);
                var freshKey = new ParallelTaskKey(1, SYSTEM, 0);
                try {
                    source.set(0, 17);
                    assertTrue(publisher.publish(Revision.INITIAL, source).isOk());
                    var oldBatch = new ParallelResultBatch(publisher, Revision.INITIAL, 0,
                            List.of(oldKey, oldSlowKey));
                    var slow = submit(tracker, new ParallelIntTask(oldSlowKey, Revision.INITIAL, (length, read) -> {
                        started.countDown();
                        try {
                            if (!release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                                throw new AssertionError("Expected cancellation");
                            }
                        } catch (InterruptedException cancellation) {
                            interrupted.countDown();
                            await(release);
                        }
                        assertEquals(17, read.applyAsInt(0));
                        return read.applyAsInt(0);
                    }));
                    await(started);
                    var fast = submit(tracker,
                            new ParallelIntTask(oldKey, Revision.INITIAL, (length, read) -> read.applyAsInt(0)));
                    var oldResult = result(fast);
                    assertEquals(ParallelResultAdmission.ACCEPTED, oldBatch.admit(oldResult));
                    source.set(0, 43);
                    var next = new Revision(1);
                    assertTrue(publisher.publish(next, source).isOk());
                    assertEquals(1, tracker.cancelObsolete(next));
                    await(interrupted);
                    assertThrows(CancellationException.class, slow.future()::get);
                    assertFalse(slow.isQuiescent());
                    assertEquals(0, publisher.reclaimReady());
                    assertEquals(3L * BYTES, budget.reservedBytes());
                    assertEquals(ParallelMergeStatus.STALE_REVISION, oldBatch.merge(values -> {
                        throw new AssertionError("Old batch merged");
                    }));
                    var freshBatch = new ParallelResultBatch(publisher, next, 1, List.of(freshKey));
                    var fresh = submit(tracker,
                            new ParallelIntTask(freshKey, next, (length, read) -> read.applyAsInt(0)));
                    assertEquals(ParallelResultAdmission.UNKNOWN_TASK, freshBatch.admit(oldResult));
                    assertEquals(ParallelResultAdmission.ACCEPTED, freshBatch.admit(result(fresh)));
                    assertEquals(ParallelMergeStatus.MERGED, freshBatch.merge(values ->
                            assertEquals(List.of(new ParallelIntResult(freshKey, next, 43)), values)));
                    assertFalse(slow.isQuiescent());
                    assertEquals(0, publisher.reclaimReady());
                } finally {
                    release.countDown();
                    tracker.stop();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    tracker.reapQuiescent();
                    publisher.retire();
                    publisher.reclaimReady();
                }
                assertTrue(tracker.isDrained());
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
