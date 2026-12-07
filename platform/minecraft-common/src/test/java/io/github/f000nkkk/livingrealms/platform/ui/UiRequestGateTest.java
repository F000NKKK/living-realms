package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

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
        gate.retain(OTHER::equals);
        assertTrue(gate.issue(OTHER, WORLD, TOKEN, "draft", 12));
        gate.retain(OTHER::equals);
        assertTrue(gate.consume(OTHER, WORLD, TOKEN, "draft", 12));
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
    void supportsNonSpatialScope() {
        var gate = new UiRequestGate<Integer, String>(1, 10, 2);
        assertTrue(gate.issue(PLAYER, 42, TOKEN, "offer", 0));
        assertFalse(gate.consume(PLAYER, 43, TOKEN, "offer", 0));
        assertTrue(gate.issue(PLAYER, 42, NEXT, "offer", 2));
        assertTrue(gate.consume(PLAYER, 42, NEXT, "offer", 2));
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
        gate.retain(player -> false);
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
        assertThrows(NullPointerException.class, () -> gate.invalidate(null));
        assertThrows(NullPointerException.class, () -> gate.retain(null));
        assertWrongThread(() -> gate.issue(PLAYER, WORLD, TOKEN, "draft", 0));
        assertWrongThread(() -> gate.consume(PLAYER, WORLD, TOKEN, "draft", 0));
        assertWrongThread(() -> gate.invalidate(PLAYER));
        assertWrongThread(() -> gate.retain(player -> false));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
