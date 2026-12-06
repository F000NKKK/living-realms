package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParallelResultBatchTest {

    private static final long TICK = 7;
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "sum");
    private static final ParallelTaskKey A = new ParallelTaskKey(TICK, SYSTEM, 0);
    private static final ParallelTaskKey B = new ParallelTaskKey(TICK, SYSTEM, 1);
    private static final ParallelTaskKey UNKNOWN = new ParallelTaskKey(TICK, SYSTEM, 2);
    private static final Revision NEXT = new Revision(1);
    private static final int BYTES = Integer.BYTES;

    @Test
    void admissionIsBoundedFreshAndNeverOverwritesAnAcceptedResult() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(3L * BYTES);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var keys = new ArrayList<>(List.of(A, B));
                var batch = new ParallelResultBatch(publisher, Revision.INITIAL, TICK, keys);
                keys.clear();
                var a = new ParallelIntResult(A, Revision.INITIAL, 12);
                var b = new ParallelIntResult(B, Revision.INITIAL, 34);
                assertFalse(batch.isCurrent());
                assertFalse(batch.isComplete());
                assertEquals(0, batch.acceptedCount());
                assertEquals(ParallelResultAdmission.STALE_REVISION, batch.admit(a));
                assertTrue(publisher.publish(Revision.INITIAL, source).isOk());
                assertTrue(batch.isCurrent());
                assertEquals(ParallelResultAdmission.UNKNOWN_TASK,
                        batch.admit(new ParallelIntResult(UNKNOWN, Revision.INITIAL, 0)));
                assertEquals(ParallelResultAdmission.STALE_REVISION,
                        batch.admit(new ParallelIntResult(A, NEXT, 0)));
                assertEquals(0, batch.acceptedCount());
                assertTrue(batch.result(A).isNone());
                assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(b));
                assertFalse(batch.isComplete());
                assertEquals(1, batch.acceptedCount());
                assertEquals(ParallelResultAdmission.DUPLICATE,
                        batch.admit(new ParallelIntResult(B, Revision.INITIAL, 999)));
                assertSame(b, batch.result(B).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(a));
                assertEquals(2, batch.acceptedCount());
                assertTrue(batch.isComplete());
                assertSame(a, batch.result(A).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertTrue(batch.result(UNKNOWN).isNone());
                assertTrue(publisher.publish(NEXT, source).isOk());
                assertFalse(batch.isCurrent());
                assertTrue(batch.isComplete());
                assertEquals(ParallelResultAdmission.STALE_REVISION, batch.admit(a));
                var fresh = new ParallelResultBatch(publisher, NEXT, TICK, List.of(A));
                assertTrue(fresh.isCurrent());
                assertEquals(ParallelResultAdmission.ACCEPTED,
                        fresh.admit(new ParallelIntResult(A, NEXT, 1)));
                publisher.retire();
                assertFalse(fresh.isCurrent());
                assertEquals(2, publisher.reclaimReady());
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void validatesExpectedKeysAndOwnerBeforeAccess() throws InterruptedException {
        var publisher = new IntSnapshotPublisher(new MemoryBudget(BYTES), MemoryBackend.HEAP, 1);
        assertThrows(NullPointerException.class,
                () -> new ParallelResultBatch(null, NEXT, TICK, List.of()));
        assertThrows(NullPointerException.class,
                () -> new ParallelResultBatch(publisher, null, TICK, List.of()));
        assertThrows(NullPointerException.class,
                () -> new ParallelResultBatch(publisher, NEXT, TICK, null));
        assertThrows(IllegalArgumentException.class,
                () -> new ParallelResultBatch(publisher, NEXT, -1, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ParallelResultBatch(publisher, NEXT, TICK + 1, List.of(A)));
        assertThrows(IllegalArgumentException.class,
                () -> new ParallelResultBatch(publisher, NEXT, TICK, List.of(A, A)));
        var empty = new ParallelResultBatch(publisher, NEXT, TICK, List.of());
        assertTrue(empty.isComplete());
        assertEquals(0, empty.acceptedCount());
        assertThrows(NullPointerException.class, () -> empty.admit(null));
        assertThrows(NullPointerException.class, () -> empty.result(null));
        var result = new ParallelIntResult(A, NEXT, 1);
        for (Runnable operation : List.<Runnable>of(empty::isCurrent, empty::isComplete,
                empty::acceptedCount, () -> empty.admit(result), () -> empty.result(A))) {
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
        publisher.retire();
        assertTrue(publisher.isDrained());
    }
}
