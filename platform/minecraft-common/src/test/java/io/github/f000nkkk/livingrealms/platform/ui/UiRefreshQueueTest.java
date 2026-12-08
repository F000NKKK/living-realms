package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiRefreshQueueTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);

    @Test
    void coalescesWithoutPostponingAndReleasesCapacityAtDueTick() {
        var queue = new UiRefreshQueue<Integer>(2, 2);
        var delivered = new ArrayList<Integer>();
        assertTrue(queue.schedule(FIRST, 10, 4));
        assertTrue(queue.schedule(FIRST, 10, 5));
        assertTrue(queue.schedule(SECOND, 20, 5));
        assertFalse(queue.schedule(THIRD, 30, 5));
        queue.drain(5, (player, context) -> delivered.add(context));
        assertEquals(List.of(), delivered);
        queue.drain(6, (player, context) -> {
            assertEquals(FIRST, player);
            delivered.add(context);
        });
        assertEquals(List.of(10), delivered);
        assertTrue(queue.schedule(THIRD, 30, 6));
        queue.drain(7, (player, context) -> {
            assertEquals(SECOND, player);
            delivered.add(context);
        });
        queue.drain(8, (player, context) -> {
            assertEquals(THIRD, player);
            delivered.add(context);
        });
        queue.drain(9, (player, context) -> { throw new AssertionError(); });
        assertEquals(List.of(10, 20, 30), delivered);
    }

    @Test
    void replacesChangedContextAndCancelsObsoletePublication() {
        var queue = new UiRefreshQueue<String>(1, 2);
        var delivered = new ArrayList<String>();
        assertTrue(queue.schedule(FIRST, "offer-a", 0));
        assertTrue(queue.schedule(FIRST, "offer-b", 1));
        queue.drain(2, (player, context) -> delivered.add(context));
        assertEquals(List.of(), delivered);
        queue.drain(3, (player, context) -> delivered.add(context));
        assertEquals(List.of("offer-b"), delivered);
        assertTrue(queue.schedule(FIRST, "offer-c", 4));
        queue.cancel(SECOND);
        queue.cancel(FIRST);
        assertTrue(queue.schedule(SECOND, "offer-d", 5));
        queue.drain(7, (player, context) -> delivered.add(context));
        assertEquals(List.of("offer-b", "offer-d"), delivered);
    }

    @Test
    void refusesOverflowWithoutReplacingPendingContextAndAcceptsExactLimit() {
        var queue = new UiRefreshQueue<Integer>(1, 2);
        var delivered = new ArrayList<Integer>();
        assertTrue(queue.schedule(FIRST, 1, Long.MAX_VALUE - 2));
        assertFalse(queue.schedule(FIRST, 2, Long.MAX_VALUE - 1));
        assertTrue(queue.schedule(FIRST, 1, Long.MAX_VALUE));
        queue.drain(Long.MAX_VALUE - 1, (player, context) -> delivered.add(context));
        assertEquals(List.of(), delivered);
        queue.drain(Long.MAX_VALUE, (player, context) -> delivered.add(context));
        assertEquals(List.of(1), delivered);
        assertFalse(queue.schedule(SECOND, 2, Long.MAX_VALUE));
    }

    @Test
    void retentionImmediatelyReleasesObsoleteContextsAndPreservesLiveOrder() {
        var queue = new UiRefreshQueue<String>(2, 5);
        var delivered = new ArrayList<String>();
        assertTrue(queue.schedule(FIRST, "old", 0));
        assertTrue(queue.schedule(SECOND, "live", 1));
        queue.retain((id, context) -> id.equals(SECOND) && context.equals("live"));
        assertTrue(queue.schedule(THIRD, "replacement", 2));
        queue.drain(5, (id, context) -> delivered.add(context));
        assertEquals(List.of(), delivered);
        queue.drain(7, (id, context) -> delivered.add(context));
        assertEquals(List.of("live", "replacement"), delivered);
        queue.retain((id, context) -> { throw new AssertionError(); });
    }

    @Test
    void recycledEntriesDoNotLeakContextOrDeadlineAcrossCancellationAndReplacement() {
        var queue = new UiRefreshQueue<String>(1, 2);
        var delivered = new ArrayList<String>();
        assertTrue(queue.schedule(FIRST, "cancelled", 10));
        queue.cancel(FIRST);
        assertTrue(queue.schedule(SECOND, "second", 0));
        assertTrue(queue.schedule(SECOND, "updated", 1));
        queue.drain(2, (id, context) -> delivered.add(context));
        assertEquals(List.of(), delivered);
        queue.drain(3, (id, context) -> {
            assertEquals(SECOND, id);
            delivered.add(context);
        });
        assertTrue(queue.schedule(THIRD, "third", 4));
        queue.drain(6, (id, context) -> {
            assertEquals(THIRD, id);
            delivered.add(context);
        });
        assertEquals(List.of("updated", "third"), delivered);
    }

    @Test
    void deadlineFastPathHandlesReplacementCancellationAndEarlierInsertion() {
        var queue = new UiRefreshQueue<String>(3, 5);
        var delivered = new ArrayList<String>();
        assertTrue(queue.schedule(FIRST, "late", 20));
        assertTrue(queue.schedule(SECOND, "early", 0));
        queue.cancel(SECOND);
        queue.drain(5, (p, c) -> delivered.add(c));
        assertEquals(List.of(), delivered);
        assertTrue(queue.schedule(THIRD, "earlier", 5));
        assertTrue(queue.schedule(FIRST, "later", 30));
        for (int tick = 6; tick < 10; tick++) {
            queue.drain(tick, (p, c) -> { throw new AssertionError(); });
        }
        queue.drain(10, (p, c) -> delivered.add(c));
        assertEquals(List.of("earlier"), delivered);
        queue.retain((p, c) -> false);
        assertTrue(queue.schedule(SECOND, "new", 40));
        queue.drain(44, (p, c) -> { throw new AssertionError(); });
        queue.drain(45, (p, c) -> delivered.add(c));
        assertEquals(List.of("earlier", "new"), delivered);
    }

    @Test
    void failedConsumerDoesNotLoseOtherDueEntriesOrPostponeThem() {
        var queue = new UiRefreshQueue<String>(3, 2);
        var delivered = new ArrayList<String>();
        assertTrue(queue.schedule(FIRST, "failure", 0));
        assertTrue(queue.schedule(SECOND, "due", 0));
        assertTrue(queue.schedule(THIRD, "future", 10));
        assertThrows(IllegalStateException.class, () -> queue.drain(2, (p, c) -> {
            assertEquals(FIRST, p);
            throw new IllegalStateException("fixture");
        }));
        queue.drain(2, (p, c) -> delivered.add(c));
        assertEquals(List.of("due"), delivered);
        queue.drain(11, (p, c) -> { throw new AssertionError(); });
        queue.drain(12, (p, c) -> delivered.add(c));
        assertEquals(List.of("due", "future"), delivered);
    }

    @Test
    void pendingLookupTracksExactContextAndLifecycleWithoutChangingDeadline() {
        var queue = new UiRefreshQueue<String>(1, 2);
        var delivered = new ArrayList<String>();
        assertFalse(queue.hasPending(FIRST, "a"));
        assertTrue(queue.schedule(FIRST, "a", 0));
        assertTrue(queue.hasPending(FIRST, new String("a")));
        assertFalse(queue.hasPending(FIRST, "b"));
        assertFalse(queue.hasPending(SECOND, "a"));
        assertTrue(queue.schedule(FIRST, "b", 1));
        assertFalse(queue.hasPending(FIRST, "a"));
        assertTrue(queue.hasPending(FIRST, "b"));
        queue.drain(2, (p, c) -> { throw new AssertionError(); });
        queue.drain(3, (p, c) -> {
            assertFalse(queue.hasPending(p, c));
            delivered.add(c);
        });
        assertEquals(List.of("b"), delivered);
        assertFalse(queue.hasPending(FIRST, "b"));
        assertTrue(queue.schedule(FIRST, "c", 4));
        queue.cancel(FIRST);
        assertFalse(queue.hasPending(FIRST, "c"));
        assertTrue(queue.schedule(SECOND, "d", 5));
        queue.retain((p, c) -> false);
        assertFalse(queue.hasPending(SECOND, "d"));
    }

    @Test
    void removesFailedPublicationAndRejectsInvalidContracts() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new UiRefreshQueue<>(0, 2));
        assertThrows(IllegalArgumentException.class, () -> new UiRefreshQueue<>(1, 0));
        var queue = new UiRefreshQueue<Integer>(1, 2);
        assertThrows(NullPointerException.class, () -> queue.schedule(null, 1, 0));
        assertThrows(NullPointerException.class, () -> queue.schedule(FIRST, null, 0));
        assertThrows(IllegalArgumentException.class, () -> queue.schedule(FIRST, 1, -1));
        assertFalse(queue.schedule(FIRST, 1, Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> queue.drain(-1, (p, c) -> {}));
        assertThrows(NullPointerException.class, () -> queue.drain(0, null));
        assertThrows(NullPointerException.class, () -> queue.hasPending(null, 1));
        assertThrows(NullPointerException.class, () -> queue.hasPending(FIRST, null));
        assertThrows(NullPointerException.class, () -> queue.cancel(null));
        assertThrows(NullPointerException.class, () -> queue.retain(null));
        assertTrue(queue.schedule(FIRST, 1, 0));
        assertThrows(IllegalStateException.class, () -> queue.drain(2, (p, c) -> {
            throw new IllegalStateException();
        }));
        assertTrue(queue.schedule(SECOND, 2, 2));
        assertWrongThread(() -> queue.schedule(FIRST, 1, 2));
        assertWrongThread(() -> queue.drain(4, (p, c) -> {}));
        assertWrongThread(() -> queue.hasPending(SECOND, 2));
        assertWrongThread(() -> queue.cancel(SECOND));
        assertWrongThread(() -> queue.retain((id, context) -> true));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
