package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParallelResultMergeTest {

    private static final long TICK = 3;
    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final ParallelTaskKey FIRST = new ParallelTaskKey(TICK, A, 0);
    private static final ParallelTaskKey SECOND = new ParallelTaskKey(TICK, A, 1);
    private static final ParallelTaskKey THIRD = new ParallelTaskKey(TICK, B, 0);
    private static final Revision REVISION = Revision.INITIAL;
    private static final int BYTES = Integer.BYTES;
    private static final Consumer<List<ParallelIntResult>> FORBIDDEN = results -> {
        throw new AssertionError("Unexpected merge");
    };

    private static ParallelIntResult result(ParallelTaskKey key, long value) {
        return new ParallelIntResult(key, REVISION, value);
    }

    @Test
    void allArrivalPermutationsMergeInCanonicalOrderExactlyOnce() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2L * BYTES);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                assertTrue(publisher.publish(REVISION, source).isOk());
                try {
                    var a = result(FIRST, 10);
                    var b = result(SECOND, 20);
                    var c = result(THIRD, 30);
                    var canonical = List.of(a, b, c);
                    for (var arrival : List.of(List.of(a, b, c), List.of(a, c, b),
                            List.of(b, a, c), List.of(b, c, a), List.of(c, a, b), List.of(c, b, a))) {
                        var batch = new ParallelResultBatch(publisher, REVISION, TICK,
                                List.of(THIRD, FIRST, SECOND));
                        assertEquals(ParallelMergeStatus.INCOMPLETE, batch.merge(FORBIDDEN));
                        for (var value : arrival) {
                            assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(value));
                        }
                        var applied = new ArrayList<Long>();
                        assertEquals(ParallelMergeStatus.MERGED, batch.merge(ordered -> {
                            assertEquals(canonical, ordered);
                            assertThrows(UnsupportedOperationException.class, ordered::clear);
                            assertEquals(ParallelMergeStatus.ALREADY_MERGED, batch.merge(FORBIDDEN));
                            ordered.forEach(value -> applied.add(value.value()));
                        }));
                        assertEquals(List.of(10L, 20L, 30L), applied);
                        assertEquals(ParallelMergeStatus.ALREADY_MERGED, batch.merge(FORBIDDEN));
                        assertEquals(3, batch.acceptedCount());
                    }
                    var empty = new ParallelResultBatch(publisher, REVISION, TICK, List.of());
                    assertEquals(ParallelMergeStatus.MERGED, empty.merge(results -> assertTrue(results.isEmpty())));
                    assertEquals(ParallelMergeStatus.ALREADY_MERGED, empty.merge(FORBIDDEN));
                } finally {
                    publisher.retire();
                    publisher.reclaimReady();
                }
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void staleCompleteBatchesNeverReachTheCallback() {
        var budget = new MemoryBudget(3L * BYTES);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var publisher = new IntSnapshotPublisher(budget, MemoryBackend.HEAP, 1);
            var batch = new ParallelResultBatch(publisher, REVISION, TICK, List.of(FIRST));
            try {
                assertEquals(ParallelMergeStatus.STALE_REVISION, batch.merge(FORBIDDEN));
                assertTrue(publisher.publish(REVISION, source).isOk());
                assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(result(FIRST, 1)));
                assertTrue(batch.isComplete());
                var next = new Revision(1);
                assertTrue(publisher.publish(next, source).isOk());
                assertEquals(ParallelMergeStatus.STALE_REVISION, batch.merge(FORBIDDEN));
                var fresh = new ParallelResultBatch(publisher, next, TICK, List.of());
                publisher.retire();
                assertEquals(ParallelMergeStatus.STALE_REVISION, fresh.merge(FORBIDDEN));
            } finally {
                publisher.retire();
                publisher.reclaimReady();
            }
            assertTrue(publisher.isDrained());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void callbackFailureConsumesBatchAndForeignThreadCannotMerge() throws InterruptedException {
        var budget = new MemoryBudget(2L * BYTES);
        try (var scope = new MemoryScope(budget, MemoryBackend.NATIVE)) {
            var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var publisher = new IntSnapshotPublisher(budget, MemoryBackend.NATIVE, 1);
            assertTrue(publisher.publish(REVISION, source).isOk());
            try {
                var batch = new ParallelResultBatch(publisher, REVISION, TICK, List.of(FIRST));
                assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(result(FIRST, 1)));
                assertThrows(NullPointerException.class, () -> batch.merge(null));
                var observed = new AtomicReference<Throwable>();
                var thread = new Thread(() -> {
                    try {
                        batch.merge(FORBIDDEN);
                    } catch (Throwable failure) {
                        observed.set(failure);
                    }
                });
                thread.start();
                thread.join();
                assertInstanceOf(WrongThreadException.class, observed.get());
                var failure = new IllegalStateException("Injected merge failure");
                assertSame(failure, assertThrows(IllegalStateException.class, () -> batch.merge(values -> {
                    assertEquals(1, values.size());
                    throw failure;
                })));
                assertEquals(ParallelMergeStatus.ALREADY_MERGED, batch.merge(FORBIDDEN));
            } finally {
                publisher.retire();
                publisher.reclaimReady();
            }
        }
        assertEquals(0, budget.reservedBytes());
    }
}
