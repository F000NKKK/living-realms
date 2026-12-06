package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class IntSnapshotPublisherTest {

    private static final int LENGTH = 4;
    private static final int BYTES = LENGTH * Integer.BYTES;

    private static VersionedIntLease borrow(IntSnapshotPublisher publisher) {
        return publisher.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); });
    }

    @Test
    void boundedRetirementPreservesVersionsAndReclaimsOutOfOrder() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(3 * BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 2);
                assertTrue(publisher.tryBorrow().isNone());
                assertTrue(publisher.currentRevision().isNone());
                assertFalse(publisher.isDrained());
                assertEquals(0, publisher.reclaimReady());
                var r0 = Revision.INITIAL;
                var r1 = new Revision(1);
                var r2 = new Revision(2);
                var r3 = new Revision(3);
                source.set(0, 10);
                assertEquals(ok(SnapshotPublishStatus.PUBLISHED), publisher.publish(r0, source));
                var old = borrow(publisher);
                assertEquals(r0, old.revision());
                assertEquals(10, old.lease().get(0));
                assertEquals(ok(SnapshotPublishStatus.STALE_REVISION), publisher.publish(r0, source));
                source.set(0, 20);
                assertEquals(ok(SnapshotPublishStatus.PUBLISHED), publisher.publish(r1, source));
                assertEquals(ok(SnapshotPublishStatus.STALE_REVISION), publisher.publish(r0, source));
                source.set(0, 30);
                assertEquals(ok(SnapshotPublishStatus.PUBLISHED), publisher.publish(r2, source));
                var latest = borrow(publisher);
                assertEquals(r2, latest.revision());
                assertEquals(r2, publisher.currentRevision().unwrapOrElse(() -> { throw new AssertionError(); }));
                assertEquals(30, latest.lease().get(0));
                assertEquals(10, old.lease().get(0));
                assertEquals(2, publisher.retiredCount());
                assertEquals(3 * BYTES, budget.reservedBytes());
                assertEquals(ok(SnapshotPublishStatus.RETIREMENT_FULL), publisher.publish(r3, source));
                assertEquals(1, publisher.reclaimReady());
                assertEquals(1, publisher.retiredCount());
                assertEquals(2 * BYTES, budget.reservedBytes());
                source.set(0, 40);
                assertEquals(ok(SnapshotPublishStatus.PUBLISHED), publisher.publish(r3, source));
                assertThrows(IllegalStateException.class, () -> publisher.tryBorrow((revision, lease) -> {
                    throw new IllegalStateException("Injected publication wrapper failure");
                }));
                publisher.retire();
                publisher.retire();
                assertEquals(ok(SnapshotPublishStatus.CLOSED), publisher.publish(new Revision(4), source));
                assertTrue(publisher.tryBorrow().isNone());
                assertTrue(publisher.currentRevision().isNone());
                assertFalse(publisher.isDrained());
                assertEquals(1, publisher.reclaimReady());
                assertEquals(2, publisher.retiredCount());
                assertFalse(publisher.isDrained());
                assertEquals(30, latest.lease().get(0));
                latest.close();
                assertEquals(1, publisher.reclaimReady());
                assertFalse(publisher.isDrained());
                old.close();
                assertEquals(1, publisher.reclaimReady());
                assertTrue(publisher.isDrained());
                assertEquals(0, publisher.reclaimReady());
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void budgetRejectionDoesNotChangeCurrentAndShutdownWaitsForCurrentLease() {
        var budget = new MemoryBudget(BYTES);
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var source = scope.allocateIntArray(LENGTH)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var publisher = new IntSnapshotPublisher(budget, MemoryBackend.NATIVE, 1);
            assertEquals(ok(SnapshotPublishStatus.PUBLISHED), publisher.publish(Revision.INITIAL, source));
            assertEquals(err(new MemoryBudgetExceeded(BYTES, 0)), publisher.publish(new Revision(1), source));
            var lease = borrow(publisher);
            assertEquals(Revision.INITIAL, lease.revision());
            assertEquals(0, publisher.retiredCount());
            publisher.retire();
            assertEquals(0, publisher.reclaimReady());
            assertFalse(publisher.isDrained());
            lease.close();
            assertEquals(1, publisher.reclaimReady());
            assertTrue(publisher.isDrained());
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void invalidConfigurationAndForeignOwnerOperationsAreRejected() throws Exception {
        var budget = new MemoryBudget(BYTES);
        assertThrows(NullPointerException.class, () -> new IntSnapshotPublisher(null, MemoryBackend.HEAP, 1));
        assertThrows(NullPointerException.class, () -> new IntSnapshotPublisher(budget, null, 1));
        assertThrows(IllegalArgumentException.class, () -> new IntSnapshotPublisher(budget, MemoryBackend.HEAP, 0));
        var empty = new IntSnapshotPublisher(budget, MemoryBackend.HEAP, 1);
        empty.retire();
        assertTrue(empty.isDrained());
        assertEquals(0, empty.reclaimReady());
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var source = scope.allocateIntArray(LENGTH)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var publisher = new IntSnapshotPublisher(budget, MemoryBackend.HEAP, 1);
            assertThrows(NullPointerException.class, () -> publisher.publish(null, source));
            assertThrows(NullPointerException.class, () -> publisher.publish(Revision.INITIAL, null));
            source.set(0, 42);
            publisher.publish(Revision.INITIAL, source);
            var pool = Executors.newSingleThreadExecutor();
            try {
                var read = pool.submit(() -> {
                    try (var lease = borrow(publisher)) {
                        return lease.lease().get(0);
                    }
                });
                assertEquals(42, read.get(5, TimeUnit.SECONDS).intValue());
                for (Runnable operation : java.util.List.<Runnable>of(
                        () -> publisher.publish(new Revision(1), source), publisher::retire,
                        publisher::reclaimReady, publisher::retiredCount, publisher::isDrained)) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            publisher.retire();
            assertEquals(1, publisher.reclaimReady());
            assertTrue(publisher.isDrained());
        }
    }
}
