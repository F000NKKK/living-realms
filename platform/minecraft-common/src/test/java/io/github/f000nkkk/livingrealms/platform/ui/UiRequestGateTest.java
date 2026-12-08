package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiRequestGateTest {

    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final UUID TOKEN = new UUID(1, 1);
    private static final UUID NEXT = new UUID(1, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ELSEWHERE = new NamespacedId("test", "elsewhere");

    private static UiRequestGate<NamespacedId, String> gate() {
        return new UiRequestGate<>(1, 10, 2);
    }

    @Test
    void singleUseCooldownAndCapacity() {
        var gate = gate();
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        assertFalse(gate.issue(OTHER, WORLD, NEXT, "draft", 0));
        assertFalse(gate.consume(OTHER, WORLD, TOKEN, "draft", 0));
        assertFalse(gate.consume(PLAYER, WORLD, NEXT, "draft", 0));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertFalse(gate.issue(PLAYER, WORLD, NEXT, "draft", 1));
        assertFalse(gate.issue(PLAYER, WORLD, TOKEN, "draft", 2));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 2));
        assertFalse(gate.issue(PLAYER, WORLD, TOKEN, "draft", 1));
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 2));
        assertTrue(gate.consume(PLAYER, WORLD, NEXT, "draft", 11));
        gate.retain((player, scope) -> OTHER.equals(player));
        assertTrue(gate.issue(OTHER, WORLD, TOKEN, "draft", 12));
        gate.retain((player, scope) -> OTHER.equals(player));
        assertTrue(gate.consume(OTHER, WORLD, TOKEN, "draft", 12));
    }

    @Test
    void preflightDoesNotSpendTicketsOrReserveCapacityAndMatchesIssueLimits() {
        var gate = gate();
        assertTrue(gate.canIssue(PLAYER, 5));
        assertTrue(gate.canIssue(OTHER, 5));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 5));
        assertFalse(gate.canIssue(OTHER, 100));
        assertFalse(gate.canIssue(PLAYER, 4));
        assertFalse(gate.canIssue(PLAYER, 5));
        assertFalse(gate.canIssue(PLAYER, 6));
        assertTrue(gate.canIssue(PLAYER, 7));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "draft", 7));
        assertTrue(gate.canIssue(PLAYER, 7));
        assertFalse(gate.issue(PLAYER, WORLD, TOKEN, "draft", 7));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 7));
        assertFalse(gate.canIssue(PLAYER, 8));
        assertTrue(gate.close(PLAYER, WORLD));
        assertTrue(gate.canIssue(OTHER, 8));
    }

    @Test
    void staleContextDimensionAndExpirySpendMatchingTicket() {
        var gate = gate();
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 5));
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "changed", 5));
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 5));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 7));
        assertFalse(gate.consume(PLAYER, ELSEWHERE, NEXT, "draft", 7));
        assertFalse(gate.consume(PLAYER, WORLD, NEXT, "draft", 7));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 9));
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 19));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 20));
        assertFalse(gate.consume(PLAYER, WORLD, NEXT, "draft", 19));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", Long.MAX_VALUE - 2));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "draft", Long.MAX_VALUE));
    }

    @Test
    void rejectsUnmatchedTicketsBeforeEvaluatingWorldContext() {
        var gate = gate();
        java.util.function.Supplier<String> mustNotCapture = () -> { throw new AssertionError("world context captured"); };
        assertTrue(gate.consumeResult(PLAYER, WORLD, TOKEN, mustNotCapture, 0)
                .isErrAnd(e -> e == UiError.REQUEST_TICKET));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 5));
        assertTrue(gate.consumeResult(PLAYER, WORLD, NEXT, mustNotCapture, 5)
                .isErrAnd(e -> e == UiError.REQUEST_TICKET));
        assertTrue(gate.consumeResult(PLAYER, WORLD, TOKEN, () -> "draft", 5).isOk());
        assertTrue(gate.consumeResult(PLAYER, WORLD, TOKEN, mustNotCapture, 6)
                .isErrAnd(e -> e == UiError.REQUEST_TICKET));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 7));
        assertTrue(gate.consumeResult(PLAYER, WORLD, NEXT, mustNotCapture, 17)
                .isErrAnd(e -> e == UiError.REQUEST_STALE_CONTEXT));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 18));
        assertTrue(gate.consumeResult(PLAYER, ELSEWHERE, TOKEN, mustNotCapture, 18)
                .isErrAnd(e -> e == UiError.REQUEST_STALE_CONTEXT));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 20));
        assertTrue(gate.consumeResult(PLAYER, WORLD, NEXT, mustNotCapture, 19)
                .isErrAnd(e -> e == UiError.REQUEST_STALE_CONTEXT));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 22));
        assertTrue(gate.consumeResult(PLAYER, WORLD, TOKEN, () -> "changed", 22)
                .isErrAnd(e -> e == UiError.REQUEST_STALE_CONTEXT));
        assertTrue(gate.consumeResult(PLAYER, WORLD, TOKEN, mustNotCapture, 22)
                .isErrAnd(e -> e == UiError.REQUEST_TICKET));
    }

    @Test
    void scopeComparisonDoesNotDependOnSpentState() {
        var gate = gate();
        assertFalse(gate.hasScope(PLAYER, WORLD));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        assertTrue(gate.hasScope(PLAYER, WORLD));
        assertFalse(gate.hasScope(PLAYER, ELSEWHERE));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertTrue(gate.hasScope(PLAYER, WORLD));
        assertTrue(gate.close(PLAYER, WORLD));
        assertFalse(gate.hasScope(PLAYER, WORLD));
    }

    @Test
    void supportsNonSpatialScope() {
        var gate = new UiRequestGate<Integer, String>(1, 10, 2);
        assertTrue(gate.issue(PLAYER, 42, TOKEN, "offer", 0));
        assertFalse(gate.consume(PLAYER, 43, TOKEN, "offer", 0));
        assertTrue(gate.issue(PLAYER, 42, NEXT, "offer", 2));
        assertTrue(gate.consume(PLAYER, 42, NEXT, "offer", 2));
    }

    @Test
    void visitsOnlyLiveUnspentSnapshotsAfterCooldown() {
        var gate = new UiRequestGate<Integer, String>(2, 10, 2);
        var visited = new ArrayList<UiRequestGate.Published<Integer, String>>();
        assertTrue(gate.issue(PLAYER, 42, TOKEN, "offer-a", 5));
        assertTrue(gate.issue(OTHER, 43, NEXT, "offer-b", 6));
        gate.visitRefreshCandidates(4, (player, snapshot) -> { throw new AssertionError(); });
        gate.visitRefreshCandidates(6, (player, snapshot) -> { throw new AssertionError(); });
        gate.visitRefreshCandidates(7, (player, snapshot) -> {
            assertEquals(PLAYER, player);
            visited.add(snapshot);
        });
        assertEquals(List.of(new UiRequestGate.Published<>(42, "offer-a")), visited);
        assertTrue(gate.consume(PLAYER, 42, TOKEN, "offer-a", 7));
        visited.clear();
        gate.visitRefreshCandidates(8, (player, snapshot) -> {
            assertEquals(OTHER, player);
            visited.add(snapshot);
        });
        assertEquals(List.of(new UiRequestGate.Published<>(43, "offer-b")), visited);
        gate.visitRefreshCandidates(15, (player, snapshot) -> assertEquals(OTHER, player));
        gate.visitRefreshCandidates(16, (player, snapshot) -> { throw new AssertionError(); });
        gate.retain((player, scope) -> scope == 42);
        assertFalse(gate.consume(OTHER, 43, NEXT, "offer-b", 8));
        assertTrue(gate.issue(OTHER, 44, TOKEN, "offer-c", 16));
        gate.visitRefreshCandidates(18, (player, snapshot) -> {
            assertEquals(OTHER, player);
            assertEquals(new UiRequestGate.Published<>(44, "offer-c"), snapshot);
        });
    }

    @Test
    void reusesImmutablePublishedProjectionUntilNextIssue() {
        var gate = gate();
        var visited = new ArrayList<UiRequestGate.Published<NamespacedId, String>>();
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        gate.visitRefreshCandidates(2, (player, snapshot) -> visited.add(snapshot));
        gate.visitRefreshCandidates(3, (player, snapshot) -> visited.add(snapshot));
        org.junit.jupiter.api.Assertions.assertSame(visited.get(0), visited.get(1));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "draft", 3));
        gate.visitRefreshCandidates(4, (player, snapshot) -> { throw new AssertionError(); });
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "new", 4));
        gate.visitRefreshCandidates(6, (player, snapshot) -> visited.add(snapshot));
        org.junit.jupiter.api.Assertions.assertNotSame(visited.get(0), visited.get(2));
        assertEquals("draft", visited.get(0).context());
        assertEquals("new", visited.get(2).context());
    }

    @Test
    void closesOnlyMatchingSubscriptionEvenAfterTicketConsumption() {
        var gate = gate();
        assertTrue(gate.scope(PLAYER).isNone());
        assertFalse(gate.close(PLAYER, WORLD));
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        assertTrue(gate.scope(PLAYER).isSomeAnd(WORLD::equals));
        assertFalse(gate.close(PLAYER, ELSEWHERE));
        assertFalse(gate.close(OTHER, WORLD));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertTrue(gate.scope(PLAYER).isSomeAnd(WORLD::equals));
        assertTrue(gate.close(PLAYER, WORLD));
        assertTrue(gate.scope(PLAYER).isNone());
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertTrue(gate.issue(PLAYER, ELSEWHERE, NEXT, "new", 1));
        assertFalse(gate.close(PLAYER, WORLD));
        assertTrue(gate.consume(PLAYER, ELSEWHERE, NEXT, "new", 1));
        assertTrue(gate.close(PLAYER, ELSEWHERE));
    }

    @Test
    void recycledTicketsNeverRetainOldScopeTokenContextOrSpentFlag() {
        var gate = gate();
        var published = new ArrayList<UiRequestGate.Published<NamespacedId, String>>();
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "old", 100));
        gate.visitRefreshCandidates(102, (player, snapshot) -> published.add(snapshot));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "old", 102));
        assertTrue(gate.close(PLAYER, WORLD));
        assertTrue(gate.issue(OTHER, ELSEWHERE, NEXT, "new", 0));
        assertFalse(gate.hasScope(PLAYER, WORLD));
        assertFalse(gate.consume(OTHER, ELSEWHERE, TOKEN, "new", 0));
        assertTrue(gate.consume(OTHER, ELSEWHERE, NEXT, "new", 0));
        gate.retain((player, scope) -> false);
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "third", 1));
        gate.visitRefreshCandidates(3, (player, snapshot) -> published.add(snapshot));
        assertEquals(List.of(new UiRequestGate.Published<>(WORLD, "old"),
                new UiRequestGate.Published<>(WORLD, "third")), published);
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "third", 3));
    }

    @Test
    void failedReissueDoesNotModifyExistingTicketOrPublishedSnapshot() {
        var gate = gate();
        var published = new ArrayList<UiRequestGate.Published<NamespacedId, String>>();
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "old", 4));
        assertFalse(gate.issue(PLAYER, ELSEWHERE, NEXT, "new", 5));
        assertFalse(gate.issue(PLAYER, ELSEWHERE, TOKEN, "new", 6));
        gate.visitRefreshCandidates(6, (player, snapshot) -> published.add(snapshot));
        assertTrue(gate.consume(PLAYER, WORLD, TOKEN, "old", 6));
        assertTrue(gate.issue(PLAYER, ELSEWHERE, NEXT, "new", 7));
        gate.visitRefreshCandidates(9, (player, snapshot) -> published.add(snapshot));
        assertEquals(List.of(new UiRequestGate.Published<>(WORLD, "old"),
                new UiRequestGate.Published<>(ELSEWHERE, "new")), published);
        assertTrue(gate.consume(PLAYER, ELSEWHERE, NEXT, "new", 9));
    }

    @Test
    void invalidateDoesNotReleaseCooldownOrCreateState() {
        var gate = gate();
        gate.invalidate(OTHER);
        assertTrue(gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        gate.invalidate(PLAYER);
        assertFalse(gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertFalse(gate.issue(PLAYER, WORLD, NEXT, "draft", 1));
        assertTrue(gate.issue(PLAYER, WORLD, NEXT, "draft", 2));
        assertTrue(gate.consume(PLAYER, WORLD, NEXT, "draft", 2));
        gate.retain((player, scope) -> false);
        assertTrue(gate.issue(OTHER, WORLD, TOKEN, "draft", 3));
    }

    @Test
    void rejectsInvalidLimitsArgumentsAndForeignThreads() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new UiRequestGate<>(0, 10, 2));
        assertThrows(IllegalArgumentException.class, () -> new UiRequestGate<>(1, 0, 2));
        assertThrows(IllegalArgumentException.class, () -> new UiRequestGate<>(1, 10, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiRequestGate<>(1, 10, 10));
        assertThrows(IllegalArgumentException.class, () -> new UiRequestGate<>(1, 10, 11));
        var gate = gate();
        assertThrows(IllegalArgumentException.class, () -> gate.issue(PLAYER, WORLD, TOKEN, "draft", -1));
        assertThrows(IllegalArgumentException.class, () -> gate.consume(PLAYER, WORLD, TOKEN, "draft", -1));
        assertThrows(NullPointerException.class, () -> gate.issue(null, WORLD, TOKEN, "draft", 0));
        assertThrows(NullPointerException.class, () -> gate.issue(PLAYER, null, TOKEN, "draft", 0));
        assertThrows(NullPointerException.class, () -> gate.issue(PLAYER, WORLD, null, "draft", 0));
        assertThrows(NullPointerException.class, () -> gate.issue(PLAYER, WORLD, TOKEN, null, 0));
        assertThrows(NullPointerException.class, () -> gate.consume(null, WORLD, TOKEN, "draft", 0));
        assertThrows(NullPointerException.class, () -> gate.consume(PLAYER, null, TOKEN, "draft", 0));
        assertThrows(NullPointerException.class, () -> gate.consume(PLAYER, WORLD, null, "draft", 0));
        assertThrows(NullPointerException.class, () -> gate.consume(PLAYER, WORLD, TOKEN, null, 0));
        assertThrows(NullPointerException.class, () -> gate.scope(null));
        assertThrows(NullPointerException.class, () -> gate.close(null, WORLD));
        assertThrows(NullPointerException.class, () -> gate.close(PLAYER, null));
        assertThrows(NullPointerException.class, () -> gate.hasScope(null, WORLD));
        assertThrows(NullPointerException.class, () -> gate.hasScope(PLAYER, null));
        assertThrows(NullPointerException.class, () -> gate.consumeResult(PLAYER, WORLD, TOKEN, null, 0));
        assertWrongThread(() -> gate.hasScope(PLAYER, WORLD));
        assertWrongThread(() -> gate.scope(PLAYER));
        assertWrongThread(() -> gate.close(PLAYER, WORLD));
        assertThrows(NullPointerException.class, () -> gate.invalidate(null));
        assertThrows(NullPointerException.class, () -> gate.retain(null));
        assertThrows(NullPointerException.class, () -> gate.visitRefreshCandidates(0, null));
        assertThrows(IllegalArgumentException.class, () -> gate.visitRefreshCandidates(-1, (p, s) -> {}));
        assertThrows(NullPointerException.class, () -> gate.canIssue(null, 0));
        assertThrows(IllegalArgumentException.class, () -> gate.canIssue(PLAYER, -1));
        assertWrongThread(() -> gate.canIssue(PLAYER, 0));
        assertWrongThread(() -> gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        assertWrongThread(() -> gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertWrongThread(() -> gate.invalidate(PLAYER));
        assertWrongThread(() -> gate.retain((player, scope) -> false));
        assertWrongThread(() -> gate.visitRefreshCandidates(0, (p, s) -> {}));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
