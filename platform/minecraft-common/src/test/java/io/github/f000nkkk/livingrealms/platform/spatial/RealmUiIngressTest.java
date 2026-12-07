package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmUiIngressTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);

    @Test
    void limitsAttemptsPerPlayerAndGloballyUntilNextTick() {
        var ingress = new RealmUiIngress(2);
        assertTrue(ingress.admit(FIRST));
        assertFalse(ingress.admit(FIRST));
        assertTrue(ingress.admit(SECOND));
        assertFalse(ingress.admit(THIRD));
        assertFalse(ingress.admit(FIRST));
        ingress.nextTick();
        assertTrue(ingress.admit(THIRD));
        assertTrue(ingress.admit(FIRST));
        assertFalse(ingress.admit(SECOND));
        ingress.nextTick();
        assertTrue(ingress.admit(SECOND));
    }

    @Test
    void validatesLimitsArgumentsAndOwnerThread() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new RealmUiIngress(0));
        assertThrows(IllegalArgumentException.class, () -> new RealmUiIngress(-1));
        var ingress = new RealmUiIngress(1);
        assertThrows(NullPointerException.class, () -> ingress.admit(null));
        assertWrongThread(() -> ingress.admit(FIRST));
        assertWrongThread(ingress::nextTick);
        assertTrue(ingress.admit(FIRST));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
