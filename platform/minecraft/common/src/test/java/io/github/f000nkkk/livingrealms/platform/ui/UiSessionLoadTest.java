package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiSessionLoadTest {

    private static final int CAPACITY = 256;
    private static final int ROUNDS = 100;
    private static final long MEMORY_LIMIT = 16 * 1024L;
    private static final long STEP = 10L;
    private static final long DELAY = 2L;
    private static final String CONTEXT = "authoritative";
    private static final UiActionFeedback.Outcome ACCEPTED = UiActionFeedback.Outcome.ACCEPTED;

    @Test
    void sameUuidReconnectRejectsLateHelloAndRetiresOldSessionWithoutReplay() {
        var budget = new MemoryBudget(MEMORY_LIMIT);
        var peers = new UiPeerReadiness<Object>(1);
        var gate = new UiRequestGate<Object, String>(1, 100, DELAY);
        var queue = new UiRefreshQueue<Object>(1, DELAY);
        var feedback = new UiPendingFeedback<Object>(1);
        var player = new UUID(0, 1);
        var connection = new Object();
        var opened = UiIngress.create(1, budget).ok().toOptional().orElseThrow();
        try (opened) {
            long reserved = budget.reservedBytes();
            assertTrue(peers.mark(player, connection, connection));
            for (int round = 0; round < ROUNDS; round++) {
                long tick = round * STEP;
                var ticket = new UUID(1, round);
                assertTrue(opened.admit(player));
                assertTrue(gate.issue(player, connection, ticket, CONTEXT, tick));
                assertTrue(gate.consume(player, connection, ticket, CONTEXT, tick));
                assertTrue(feedback.record(player, connection, ticket, ACCEPTED).isOk());
                assertTrue(queue.schedule(player, connection, tick));

                var replacement = new Object();
                // Old transport callbacks must be rejected before the new player's ingress slot is spent.
                assertFalse(UiPeerReadiness.isCurrent(connection, replacement));
                assertFalse(UiRequestOrigin.admits(connection, replacement, () -> true));
                assertFalse(UiRequestOrigin.admits(replacement, replacement, () -> false));
                assertTrue(UiRequestOrigin.admits(replacement, replacement, () -> true));
                assertFalse(peers.mark(player, connection, replacement));
                assertFalse(peers.ready(player, replacement));
                assertTrue(peers.mark(player, replacement, replacement));
                assertFalse(peers.mark(player, connection, replacement));
                assertTrue(peers.ready(player, replacement));
                gate.retain((id, scope) -> UiPeerReadiness.isCurrent(scope, replacement));
                feedback.retain(gate::hasScope);
                queue.retain(gate::hasScope);
                assertFalse(gate.hasScope(player, connection));
                assertFalse(queue.hasPending(player, connection));
                assertTrue(feedback.peek(player, connection).isNone());
                queue.drain(tick + DELAY, (id, scope) -> { throw new AssertionError("old refresh"); });
                assertTrue(gate.consumeResult(player, replacement, ticket,
                        () -> { throw new AssertionError("stale context captured"); }, tick + DELAY).isErr());
                connection = replacement;
                opened.nextTick();
                assertEquals(reserved, budget.reservedBytes());
                assertEquals(1L, budget.snapshot().activeReservations());
            }
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    @Test
    void boundedSessionChurnWithFailedDeliveryAndRecovery() {
        var budget = new MemoryBudget(MEMORY_LIMIT);
        var players = new UUID[CAPACITY];
        for (int i = 0; i < CAPACITY; i++) {
            players[i] = new UUID(0, i);
        }
        var gate = new UiRequestGate<Long, String>(CAPACITY, 100, DELAY);
        var queue = new UiRefreshQueue<Long>(CAPACITY, DELAY);
        var feedback = new UiPendingFeedback<Long>(CAPACITY);
        var opened = UiIngress.create(CAPACITY, budget).ok().toOptional().orElseThrow();
        try (opened) {
            long reserved = budget.reservedBytes();
            assertTrue(reserved > 0 && reserved <= MEMORY_LIMIT);
            for (int round = 0; round < ROUNDS; round++) {
                long tick = round * STEP;
                long scope = round;
                var overflow = new UUID(0, CAPACITY);
                for (var player : players) {
                    var ticket = new UUID(scope + 1, player.getLeastSignificantBits());
                    assertTrue(opened.admit(player));
                    assertFalse(opened.admit(player));
                    assertTrue(gate.canIssue(player, tick));
                    assertTrue(gate.issue(player, scope, ticket, CONTEXT, tick));
                    assertFalse(gate.canIssue(player, tick + DELAY - 1));
                    assertTrue(gate.consume(player, scope, ticket, CONTEXT, tick));
                    assertFalse(gate.consume(player, scope, ticket, CONTEXT, tick));
                    assertTrue(feedback.record(player, scope, ticket, ACCEPTED).isOk());
                    assertFalse(queue.hasPending(player, scope));
                    assertTrue(queue.schedule(player, scope, tick));
                    assertTrue(queue.hasPending(player, scope));
                    assertFalse(queue.hasPending(player, scope + 1));
                }
                assertFalse(opened.admit(overflow));
                assertFalse(gate.canIssue(overflow, tick));
                assertFalse(gate.issue(overflow, scope, new UUID(1, CAPACITY), CONTEXT, tick));
                assertFalse(queue.schedule(overflow, scope, tick));
                assertTrue(feedback.record(overflow, scope, overflow, ACCEPTED).isErr());
                queue.drain(tick + DELAY, (player, current) -> {
                    assertFalse(queue.hasPending(player, current));
                    var result = feedback.peek(player, current).toOptional().orElseThrow();
                    assertEquals(ACCEPTED, result.outcome());
                    if ((player.getLeastSignificantBits() & 1L) == 0L) {
                        assertTrue(feedback.acknowledge(player, current, result));
                    }
                });
                // A failed send leaves feedback but never restores the mutation ticket.
                opened.nextTick();
                for (var player : players) {
                    boolean failed = (player.getLeastSignificantBits() & 1L) != 0L;
                    assertEquals(failed, feedback.peek(player, scope).isSome());
                    if (failed) {
                        assertTrue(queue.schedule(player, scope, tick + DELAY));
                    }
                }
                queue.drain(tick + 2 * DELAY, (player, current) -> {
                    var result = feedback.peek(player, current).toOptional().orElseThrow();
                    assertTrue(feedback.acknowledge(player, current, result));
                    assertFalse(gate.consume(player, current, result.ticket(), CONTEXT, tick + 2 * DELAY));
                });
                // Disconnect all players; all bounded stores must admit a fresh full cohort.
                gate.retain((player, current) -> false);
                feedback.retain(gate::hasScope);
                queue.retain(gate::hasScope);
                for (var player : players) {
                    assertTrue(gate.scope(player).isNone());
                    assertTrue(feedback.peek(player, scope).isNone());
                }
                opened.nextTick();
                assertEquals(reserved, budget.reservedBytes());
                assertEquals(1L, budget.snapshot().activeReservations());
            }
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }
}
