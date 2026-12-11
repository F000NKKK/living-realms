package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiPendingFeedbackTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID TICKET = new UUID(1, 1);
    private static final UUID NEXT = new UUID(1, 2);
    private static final UiActionFeedback.Outcome ACCEPTED = UiActionFeedback.Outcome.ACCEPTED;
    private static final UiActionFeedback.Outcome STALE = UiActionFeedback.Outcome.STALE;

    @Test
    void preservesFirstOutcomeAndProtectsNewScopeFromLatePublication() {
        var store = new UiPendingFeedback<Integer>(1);
        assertTrue(store.take(FIRST, 1).isNone());
        assertTrue(store.record(FIRST, 1, TICKET, ACCEPTED).isOk());
        assertTrue(store.record(FIRST, 1, NEXT, STALE).isOk());
        assertTrue(store.record(SECOND, 1, NEXT, STALE).isErrAnd(e -> e == UiError.REQUEST_UNAVAILABLE));
        assertTrue(store.take(FIRST, 1).isSomeAnd(new UiActionFeedback(TICKET, ACCEPTED)::equals));
        assertTrue(store.take(FIRST, 1).isNone());
        assertTrue(store.record(FIRST, 1, TICKET, ACCEPTED).isOk());
        assertTrue(store.record(FIRST, 2, NEXT, STALE).isOk());
        assertTrue(store.take(FIRST, 1).isNone());
        assertTrue(store.take(FIRST, 2).isSomeAnd(new UiActionFeedback(NEXT, STALE)::equals));
        assertTrue(store.record(SECOND, 3, TICKET, ACCEPTED).isOk());
        assertTrue(store.take(FIRST, 2).isNone());
        assertTrue(store.take(SECOND, 3).isSomeAnd(new UiActionFeedback(TICKET, ACCEPTED)::equals));
    }

    @Test
    void retentionAndCancellationReturnCapacityWithoutLeakingOldOutcome() {
        var store = new UiPendingFeedback<Integer>(2);
        store.record(FIRST, 1, TICKET, ACCEPTED);
        store.record(SECOND, 2, NEXT, STALE);
        store.retain((id, scope) -> id.equals(SECOND) && scope == 2);
        assertTrue(store.take(FIRST, 1).isNone());
        store.cancel(FIRST);
        store.cancel(SECOND);
        assertTrue(store.take(SECOND, 2).isNone());
        assertTrue(store.record(FIRST, 3, NEXT, STALE).isOk());
        assertTrue(store.record(SECOND, 4, TICKET, ACCEPTED).isOk());
        assertTrue(store.take(FIRST, 3).isSomeAnd(new UiActionFeedback(NEXT, STALE)::equals));
        assertTrue(store.take(SECOND, 4).isSomeAnd(new UiActionFeedback(TICKET, ACCEPTED)::equals));
    }

    @Test
    void failedPublicationRetainsFeedbackUntilExactAcknowledgement() {
        var store = new UiPendingFeedback<Integer>(1);
        assertTrue(store.peek(FIRST, 1).isNone());
        assertTrue(store.record(FIRST, 1, TICKET, ACCEPTED).isOk());
        var first = store.peek(FIRST, 1).toOptional().orElseThrow();
        assertTrue(store.peek(FIRST, 1).isSomeAnd(value -> value == first));
        assertTrue(store.peek(FIRST, 2).isNone());
        assertTrue(!store.acknowledge(SECOND, 1, first));
        assertTrue(!store.acknowledge(FIRST, 2, first));
        assertTrue(!store.acknowledge(FIRST, 1, new UiActionFeedback(TICKET, ACCEPTED)));
        assertTrue(store.peek(FIRST, 1).isSomeAnd(value -> value == first));
        assertTrue(store.acknowledge(FIRST, 1, first));
        assertTrue(!store.acknowledge(FIRST, 1, first));
        assertTrue(store.peek(FIRST, 1).isNone());
        assertTrue(store.record(FIRST, 1, TICKET, ACCEPTED).isOk());
        assertTrue(!store.acknowledge(FIRST, 1, first));
        assertTrue(store.record(FIRST, 2, NEXT, STALE).isOk());
        assertTrue(!store.acknowledge(FIRST, 1, first));
        assertTrue(store.take(FIRST, 2).isSomeAnd(new UiActionFeedback(NEXT, STALE)::equals));
    }

    @Test
    void validatesContractsAndOwnerThread() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new UiPendingFeedback<>(0));
        assertThrows(IllegalArgumentException.class, () -> new UiPendingFeedback<>(-1));
        var store = new UiPendingFeedback<Integer>(1);
        assertThrows(NullPointerException.class, () -> store.record(null, 1, TICKET, ACCEPTED));
        assertThrows(NullPointerException.class, () -> store.record(FIRST, null, TICKET, ACCEPTED));
        assertThrows(NullPointerException.class, () -> store.record(FIRST, 1, null, ACCEPTED));
        assertThrows(NullPointerException.class, () -> store.record(FIRST, 1, TICKET, null));
        var feedback = new UiActionFeedback(TICKET, ACCEPTED);
        assertThrows(NullPointerException.class, () -> store.peek(null, 1));
        assertThrows(NullPointerException.class, () -> store.peek(FIRST, null));
        assertThrows(NullPointerException.class, () -> store.acknowledge(null, 1, feedback));
        assertThrows(NullPointerException.class, () -> store.acknowledge(FIRST, null, feedback));
        assertThrows(NullPointerException.class, () -> store.acknowledge(FIRST, 1, null));
        assertThrows(NullPointerException.class, () -> store.take(null, 1));
        assertThrows(NullPointerException.class, () -> store.take(FIRST, null));
        assertThrows(NullPointerException.class, () -> store.cancel(null));
        assertThrows(NullPointerException.class, () -> store.retain(null));
        assertWrongThread(() -> store.record(FIRST, 1, TICKET, ACCEPTED));
        assertWrongThread(() -> store.peek(FIRST, 1));
        assertWrongThread(() -> store.acknowledge(FIRST, 1, feedback));
        assertWrongThread(() -> store.take(FIRST, 1));
        assertWrongThread(() -> store.cancel(FIRST));
        assertWrongThread(() -> store.retain((id, scope) -> true));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
