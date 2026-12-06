package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntUnaryOperator;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.VersionedIntLease;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParallelIntTaskTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final ParallelTaskKey KEY = new ParallelTaskKey(3, A, 1);
    private static final Revision REVISION = new Revision(2);
    private static final int LENGTH = 3;
    private static final int BYTES = LENGTH * Integer.BYTES;

    private static VersionedIntLease borrow(IntSnapshotPublisher publisher) {
        return publisher.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); });
    }

    @Test
    void taskKeysHaveDeterministicTotalOrder() {
        var ordered = List.of(new ParallelTaskKey(2, B, 9), new ParallelTaskKey(3, A, 0), KEY,
                new ParallelTaskKey(3, B, 0), new ParallelTaskKey(4, A, 0));
        for (int i = 0; i < ordered.size(); i++) {
            for (int j = 0; j < ordered.size(); j++) {
                assertEquals(Integer.compare(i, j), Integer.signum(ordered.get(i).compareTo(ordered.get(j))));
            }
        }
        assertEquals(3L, KEY.tick());
        assertEquals(A, KEY.system());
        assertEquals(1, KEY.partition());
        assertThrows(NullPointerException.class, () -> new ParallelTaskKey(0, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new ParallelTaskKey(-1, A, 0));
        assertThrows(IllegalArgumentException.class, () -> new ParallelTaskKey(0, A, -1));
    }

    @Test
    void immutableContractsRejectMissingFields() {
        IntSnapshotKernel kernel = (length, read) -> 0;
        var task = new ParallelIntTask(KEY, REVISION, kernel);
        assertSame(KEY, task.key());
        assertSame(REVISION, task.expectedRevision());
        assertSame(kernel, task.kernel());
        assertThrows(NullPointerException.class, () -> new ParallelIntTask(null, REVISION, kernel));
        assertThrows(NullPointerException.class, () -> new ParallelIntTask(KEY, null, kernel));
        assertThrows(NullPointerException.class, () -> new ParallelIntTask(KEY, REVISION, null));
        assertThrows(NullPointerException.class, () -> task.evaluate(null));
        assertThrows(NullPointerException.class, () -> new ParallelIntResult(null, REVISION, 0));
        assertThrows(NullPointerException.class, () -> new ParallelIntResult(KEY, null, 0));
    }

    @Test
    void matchingSnapshotProducesDetachedResultAndEveryExitReleasesLease() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(3L * BYTES);
            try (var scope = new MemoryScope(budget, backend)) {
                var input = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                input.set(0, Integer.MAX_VALUE);
                input.set(1, Integer.MAX_VALUE);
                input.set(2, -1);
                assertTrue(publisher.publish(REVISION, input).isOk());
                var escaped = new AtomicReference<IntUnaryOperator>();
                var task = new ParallelIntTask(KEY, REVISION, (length, read) -> {
                    assertEquals(LENGTH, length);
                    escaped.set(read);
                    long sum = 0;
                    for (int i = 0; i < length; i++) {
                        sum += read.applyAsInt(i);
                    }
                    return sum;
                });
                var lease = borrow(publisher);
                var result = task.evaluate(lease).unwrapOrElse(() -> { throw new AssertionError(); });
                assertTrue(lease.lease().isClosed());
                assertEquals(KEY, result.key());
                assertEquals(REVISION, result.revision());
                assertEquals(2L * Integer.MAX_VALUE - 1, result.value());
                assertThrows(IllegalStateException.class, () -> escaped.get().applyAsInt(0));
                var stale = borrow(publisher);
                var outdated = new ParallelIntTask(KEY, Revision.INITIAL, (length, read) -> {
                    throw new AssertionError("Mismatched revision invoked kernel");
                });
                assertTrue(outdated.evaluate(stale).isNone());
                assertTrue(stale.lease().isClosed());
                var failed = borrow(publisher);
                var failure = new IllegalArgumentException("Injected kernel failure");
                var broken = new ParallelIntTask(KEY, REVISION, (length, read) -> { throw failure; });
                assertSame(failure, assertThrows(IllegalArgumentException.class, () -> broken.evaluate(failed)));
                assertTrue(failed.lease().isClosed());
                var closed = borrow(publisher);
                closed.close();
                assertThrows(IllegalStateException.class, () -> task.evaluate(closed));
                publisher.retire();
                assertEquals(1, publisher.reclaimReady());
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
                assertEquals(2L * Integer.MAX_VALUE - 1, result.value());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
