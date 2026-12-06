package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

@Timeout(60)
final class SnapshotConcurrencyStressTest {

    private static final int WORKERS = 4;
    private static final int VERSIONS = 500;
    private static final int LENGTH = 64;
    private static final int SNAPSHOT_BYTES = LENGTH * Integer.BYTES;
    private static final int RETIREMENT_CAPACITY = 4;
    private static final int BUDGET_BYTES = (RETIREMENT_CAPACITY + 1) * SNAPSHOT_BYTES;
    private static final int WAIT_SECONDS = 10;
    private static final int CLOSE_RACES = 200;

    @Test
    void publicationAndReadingNeverMixRevisionsOrLeakBudget() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BUDGET_BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(SNAPSHOT_BYTES), backend)) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, RETIREMENT_CAPACITY);
                assertEquals(SnapshotPublishStatus.PUBLISHED, publisher.publish(Revision.INITIAL, source)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                var start = new CountDownLatch(WORKERS);
                var firstReads = new CountDownLatch(WORKERS);
                var running = new AtomicBoolean(true);
                var reads = new AtomicInteger();
                var pool = Executors.newFixedThreadPool(WORKERS);
                var tasks = new ArrayList<Future<?>>();
                try {
                    for (int worker = 0; worker < WORKERS; worker++) {
                        tasks.add(pool.submit(() -> {
                            start.countDown();
                            long previous = -1;
                            boolean first = true;
                            while (running.get() && !Thread.currentThread().isInterrupted()) {
                                if (publisher.tryBorrow() instanceof Some<VersionedIntLease>(var version)) {
                                    try (version) {
                                        long revision = version.revision().value();
                                        assertTrue(revision >= previous);
                                        previous = revision;
                                        for (int i = 0; i < LENGTH; i++) {
                                            assertEquals((int) revision, version.lease().get(i));
                                        }
                                        reads.incrementAndGet();
                                    }
                                    if (first) {
                                        first = false;
                                        firstReads.countDown();
                                    }
                                }
                            }
                        }));
                    }
                    assertTrue(start.await(WAIT_SECONDS, TimeUnit.SECONDS));
                    assertTrue(firstReads.await(WAIT_SECONDS, TimeUnit.SECONDS));
                    for (int revision = 1; revision <= VERSIONS; revision++) {
                        for (int i = 0; i < LENGTH; i++) {
                            source.set(i, revision);
                        }
                        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
                        while (true) {
                            publisher.reclaimReady();
                            var status = publisher.publish(new Revision(revision), source)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            if (status == SnapshotPublishStatus.PUBLISHED) {
                                break;
                            }
                            assertEquals(SnapshotPublishStatus.RETIREMENT_FULL, status);
                            assertTrue(System.nanoTime() < deadline, "Publication failed to make progress");
                            Thread.yield();
                        }
                        assertTrue(publisher.retiredCount() <= RETIREMENT_CAPACITY);
                        assertTrue(budget.reservedBytes() <= BUDGET_BYTES);
                    }
                    publisher.retire();
                    running.set(false);
                    for (var task : tasks) {
                        task.get(WAIT_SECONDS, TimeUnit.SECONDS);
                    }
                    publisher.reclaimReady();
                    assertTrue(publisher.isDrained());
                    assertEquals(0, budget.reservedBytes());
                    assertTrue(budget.peakBytes() <= BUDGET_BYTES);
                    assertTrue(reads.get() >= WORKERS);
                } finally {
                    running.set(false);
                    publisher.retire();
                    pool.shutdownNow();
                    assertTrue(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
                    publisher.reclaimReady();
                }
            }
        }
    }

    @Test
    void concurrentCloseAndReadHaveOnlyLegalOutcomes() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(SNAPSHOT_BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(SNAPSHOT_BYTES), backend)) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                source.set(0, 73);
                var pool = Executors.newFixedThreadPool(3);
                try {
                    for (int round = 0; round < CLOSE_RACES; round++) {
                        var snapshot = SharedIntSnapshot.copyOf(budget, backend, source)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        var lease = snapshot.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); });
                        snapshot.retire();
                        var start = new CountDownLatch(1);
                        var read = pool.submit(() -> {
                            start.await();
                            try {
                                assertEquals(73, lease.get(0));
                            } catch (IllegalStateException closed) {
                                assertTrue(lease.isClosed());
                            }
                            return null;
                        });
                        var closeA = pool.submit(() -> {
                            start.await();
                            lease.close();
                            return null;
                        });
                        var closeB = pool.submit(() -> {
                            start.await();
                            lease.close();
                            return null;
                        });
                        start.countDown();
                        // Reclamation may race with close, but not with a live read.
                        snapshot.tryReclaim();
                        for (var task : List.of(read, closeA, closeB)) {
                            task.get(WAIT_SECONDS, TimeUnit.SECONDS);
                        }
                        assertTrue(lease.isClosed());
                        assertEquals(0, snapshot.readerCount());
                        assertTrue(snapshot.tryReclaim());
                        assertEquals(0, budget.reservedBytes());
                    }
                } finally {
                    pool.shutdownNow();
                    assertTrue(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
                }
            }
        }
    }

    @Test
    void heldLeaseEnforcesBackpressureUntilReleased() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2 * SNAPSHOT_BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(SNAPSHOT_BYTES), backend)) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                publisher.publish(Revision.INITIAL, source);
                try (var old = publisher.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); })) {
                    publisher.publish(new Revision(1), source);
                    for (int attempt = 0; attempt < VERSIONS; attempt++) {
                        assertEquals(SnapshotPublishStatus.RETIREMENT_FULL,
                                publisher.publish(new Revision(2), source)
                                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                        assertEquals(0, publisher.reclaimReady());
                        assertEquals(2 * SNAPSHOT_BYTES, budget.reservedBytes());
                        assertEquals(0, old.lease().get(0));
                    }
                    publisher.retire();
                    assertEquals(1, publisher.reclaimReady());
                    assertFalse(publisher.isDrained());
                    assertEquals(SNAPSHOT_BYTES, budget.reservedBytes());
                }
                assertEquals(1, publisher.reclaimReady());
                assertTrue(publisher.isDrained());
                assertEquals(0, budget.reservedBytes());
            }
        }
    }
}
