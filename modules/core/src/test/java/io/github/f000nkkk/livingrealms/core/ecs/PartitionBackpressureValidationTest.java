package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Integration fixture for shared admission, cancellation and repeated partition lifetimes. */
final class PartitionBackpressureValidationTest {

    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "backpressure");
    private static final List<NamespacedId> NAMES = List.of(
            new NamespacedId("livingrealms", "a"),
            new NamespacedId("livingrealms", "b"),
            new NamespacedId("livingrealms", "c"));
    private static final int PARTITIONS = 3;
    private static final int JOB_CAPACITY = 2;
    private static final int ENTITY_CAPACITY = 4;
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int ROUNDS = 12;
    private static final int TIMEOUT_SECONDS = 10;
    private static final long SEED = 20261206L;
    private static final long BASELINE = DIRECTORY_BYTES + PARTITIONS * STORE_BYTES
            + (PARTITIONS + 1L) * Integer.BYTES;

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void awaitExit(ParallelSnapshotJob job) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        assertTrue(job.isQuiescent());
    }

    private static ParallelIntTask task(long tick, int partition, IntSnapshotKernel kernel) {
        return new ParallelIntTask(new ParallelTaskKey(tick, SYSTEM, partition), Revision.INITIAL, kernel);
    }

    private static PartitionBackground open(PartitionRegistry registry, PartitionRef ref,
            MemoryBudget memory, MemoryBackend backend, ComponentTypeRegistry catalog,
            SystemWorkerPool pool, IntColumn source, int value) {
        registry.openStorage(ref, memory, backend, STORE_BYTES, ENTITY_CAPACITY, catalog, STORE_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var background = registry.openBackground(ref, memory, backend, 1, pool, JOB_CAPACITY);
        source.set(0, value);
        assertEquals(ok(SnapshotPublishStatus.PUBLISHED), background.publisher().publish(Revision.INITIAL, source));
        return background;
    }

    @Test
    void rotatingAdmissionRemainsBoundedAcrossConcurrentCancellationAndReopening() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var random = new Random(SEED);
            var memory = new MemoryBudget(DIRECTORY_BYTES + PARTITIONS * STORE_LIMIT
                    + (PARTITIONS + 1L) * Integer.BYTES);
            var pool = new SystemWorkerPool(JOB_CAPACITY, JOB_CAPACITY);
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, PARTITIONS, JOB_CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var refs = new ArrayList<PartitionRef>();
                var backgrounds = new ArrayList<PartitionBackground>();
                try {
                    for (int index = 0; index < PARTITIONS; index++) {
                        var ref = registry.register(NAMES.get(index))
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        refs.add(ref);
                        backgrounds.add(open(registry, ref, memory, backend, catalog, pool, source, index));
                    }
                    assertEquals(BASELINE, memory.reservedBytes());
                    for (int round = 0; round < ROUNDS; round++) {
                        int slowIndex = (round * JOB_CAPACITY) % PARTITIONS;
                        int fastIndex = (slowIndex + 1) % PARTITIONS;
                        int waitingIndex = (fastIndex + 1) % PARTITIONS;
                        var slowRef = refs.get(slowIndex);
                        var old = backgrounds.get(slowIndex);
                        var waiting = backgrounds.get(waitingIndex);
                        var started = new CountDownLatch(JOB_CAPACITY);
                        var interrupted = new CountDownLatch(1);
                        var releaseSlow = new CountDownLatch(1);
                        var releaseFast = new CountDownLatch(1);
                        var slowTask = task(round, slowIndex, (length, read) -> {
                            started.countDown();
                            try {
                                assertTrue(releaseSlow.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                            } catch (InterruptedException cancellation) {
                                interrupted.countDown();
                                await(releaseSlow);
                            }
                            assertEquals(slowIndex, read.applyAsInt(0));
                            return read.applyAsInt(0);
                        });
                        var fastTask = task(round, fastIndex, (length, read) -> {
                            started.countDown();
                            await(releaseFast);
                            return read.applyAsInt(0);
                        });
                        boolean fail = round % 2 == 0;
                        var waitingTask = task(round, waitingIndex, (length, read) -> {
                            if (fail) {
                                throw new IllegalStateException("Injected kernel failure");
                            }
                            return read.applyAsInt(0);
                        });
                        var offers = new ArrayList<>(List.of(
                                new PartitionWorkDistributor.Offer(slowRef, slowTask),
                                new PartitionWorkDistributor.Offer(refs.get(fastIndex), fastTask),
                                new PartitionWorkDistributor.Offer(refs.get(waitingIndex), waitingTask)));
                        Collections.shuffle(offers, random);
                        try {
                            var dispatched = registry.dispatchBackground(offers, JOB_CAPACITY);
                            assertEquals(List.of(slowRef, refs.get(fastIndex)),
                                    dispatched.stream().map(result -> result.offer().partition()).toList());
                            var slow = dispatched.getFirst().outcome()
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            var fast = dispatched.getLast().outcome()
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            await(started);
                            assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                            assertEquals(err(ParallelJobRejection.GLOBAL_FULL), waiting.jobs().trySubmit(waitingTask));
                            assertTrue(registry.beginDrain(slowRef));
                            await(interrupted);
                            assertThrows(CancellationException.class, slow.future()::get);
                            assertFalse(slow.isQuiescent());
                            assertFalse(registry.pollDrain(slowRef));
                            assertEquals(err(ParallelJobRejection.GLOBAL_FULL), waiting.jobs().trySubmit(waitingTask));

                            releaseFast.countDown();
                            var fastResult = fast.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                    .unwrapOrElse(() -> { throw new AssertionError(); });
                            assertEquals(fastIndex, fastResult.value());
                            awaitExit(fast);
                            assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                            assertEquals(1, registry.reapBackgroundJobs());
                            assertEquals(1, registry.backgroundActiveCount());
                            var replacement = waiting.jobs().trySubmit(waitingTask)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            if (fail) {
                                var failure = assertThrows(ExecutionException.class,
                                        () -> replacement.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                                assertTrue(failure.getCause() instanceof IllegalStateException);
                            } else {
                                var result = replacement.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                        .unwrapOrElse(() -> { throw new AssertionError(); });
                                assertEquals(waitingIndex, result.value());
                            }
                            awaitExit(replacement);
                            assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                            assertEquals(1, registry.reapBackgroundJobs());
                            assertEquals(1, registry.backgroundActiveCount());
                            assertFalse(slow.isQuiescent());
                            assertEquals(BASELINE, memory.reservedBytes());
                            assertThrows(IllegalStateException.class, () -> registry.closeStorage(slowRef));

                            releaseSlow.countDown();
                            awaitExit(slow);
                            assertTrue(registry.pollDrain(slowRef));
                            assertEquals(0, registry.backgroundActiveCount());
                            assertEquals(0, registry.reapBackgroundJobs());
                            assertTrue(registry.closeStorage(slowRef));
                            assertEquals(BASELINE - STORE_BYTES - Integer.BYTES, memory.reservedBytes());
                            assertEquals(err(ParallelJobRejection.CLOSED), old.jobs().trySubmit(slowTask));
                            backgrounds.set(slowIndex,
                                    open(registry, slowRef, memory, backend, catalog, pool, source, slowIndex));
                            assertEquals(BASELINE, memory.reservedBytes());
                            assertEquals(0, registry.backgroundActiveCount());
                        } finally {
                            releaseFast.countDown();
                            releaseSlow.countDown();
                        }
                    }
                } finally {
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    for (var ref : refs) {
                        if (registry.storage(ref).isSome()) {
                            assertTrue(registry.beginDrain(ref));
                            assertTrue(registry.pollDrain(ref));
                            assertTrue(registry.closeStorage(ref));
                        }
                        assertTrue(registry.unregister(ref));
                    }
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, memory.reservedBytes());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
