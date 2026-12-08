package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiPeerReadinessTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    @Test
    void bindsReadinessToCurrentPeerScopeAndBoundsStorage() {
        var peers = new UiPeerReadiness<String>(1);
        assertFalse(peers.ready(FIRST, "old"));
        assertTrue(peers.mark(FIRST, "old"));
        assertTrue(peers.mark(FIRST, "old"));
        assertTrue(peers.ready(FIRST, "old"));
        assertFalse(peers.ready(FIRST, "new"));
        assertFalse(peers.mark(SECOND, "other"));
        assertFalse(peers.ready(SECOND, "other"));
        assertTrue(peers.mark(FIRST, "new"));
        assertFalse(peers.ready(FIRST, "old"));
        assertTrue(peers.ready(FIRST, "new"));
        peers.retain((id, scope) -> id.equals(FIRST) && scope.equals("new"));
        assertTrue(peers.ready(FIRST, "new"));
        peers.retain((id, scope) -> false);
        assertFalse(peers.ready(FIRST, "new"));
        assertTrue(peers.mark(SECOND, "other"));
        assertTrue(peers.ready(SECOND, "other"));
    }

    @Test
    void readinessRequiresExactConnectionNotEqualValue() {
        var peers = new UiPeerReadiness<String>(1);
        var first = new String("connection");
        var replacement = new String("connection");
        assertTrue(peers.mark(FIRST, first));
        assertTrue(peers.ready(FIRST, first));
        assertFalse(peers.ready(FIRST, replacement));
        assertTrue(peers.mark(FIRST, replacement));
        assertFalse(peers.ready(FIRST, first));
        assertTrue(peers.ready(FIRST, replacement));
    }

    @Test
    void validatesContractsAndOwnerThread() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new UiPeerReadiness<>(0));
        assertThrows(IllegalArgumentException.class, () -> new UiPeerReadiness<>(-1));
        var peers = new UiPeerReadiness<String>(1);
        assertThrows(NullPointerException.class, () -> peers.mark(null, "scope"));
        assertThrows(NullPointerException.class, () -> peers.mark(FIRST, null));
        assertThrows(NullPointerException.class, () -> peers.ready(null, "scope"));
        assertThrows(NullPointerException.class, () -> peers.ready(FIRST, null));
        assertThrows(NullPointerException.class, () -> peers.retain(null));
        assertWrongThread(() -> peers.mark(FIRST, "scope"));
        assertWrongThread(() -> peers.ready(FIRST, "scope"));
        assertWrongThread(() -> peers.retain((id, scope) -> true));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
