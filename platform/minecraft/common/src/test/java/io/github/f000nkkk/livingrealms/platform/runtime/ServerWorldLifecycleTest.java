package io.github.f000nkkk.livingrealms.platform.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ServerWorldLifecycleTest {
    @Test
    void sameOwnerAndServerAcrossStartTickSaveStopAndRestart() throws InterruptedException {
        var calls = new ArrayList<String>();
        var server = new Object();
        var lifecycle = new ServerWorldLifecycle<Object>(s -> calls.add("open"),
                s -> calls.add("tick"), () -> calls.add("save"), () -> calls.add("close"));
        lifecycle.tick(server);
        lifecycle.requestSave();
        lifecycle.stop(server);
        lifecycle.start(server);
        assertThrows(IllegalStateException.class, () -> lifecycle.start(server));
        assertThrows(IllegalStateException.class, () -> lifecycle.tick(new Object()));
        assertThrows(IllegalStateException.class, () -> lifecycle.stop(new Object()));
        var foreign = new AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try { lifecycle.requestSave(); } catch (Throwable failure) { foreign.set(failure); }
        });
        thread.start();
        thread.join();
        assertInstanceOf(IllegalStateException.class, foreign.get());
        lifecycle.tick(server);
        lifecycle.requestSave();
        lifecycle.stop(server);
        lifecycle.stop(server);
        lifecycle.start(server);
        lifecycle.stop(server);
        assertEquals(List.of("open", "tick", "save", "close", "open", "close"), calls);
    }

    @Test
    void failedOpenRollsBackAndAllowsFreshStart() {
        var first = new AtomicBoolean(true);
        var calls = new ArrayList<String>();
        var server = new Object();
        var failure = new IllegalStateException("partial world open");
        var lifecycle = new ServerWorldLifecycle<Object>(s -> {
            calls.add("open");
            if (first.getAndSet(false)) throw failure;
        }, s -> calls.add("tick"), () -> calls.add("save"), () -> calls.add("close"));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> lifecycle.start(server)));
        lifecycle.start(server);
        lifecycle.stop(server);
        assertEquals(List.of("open", "close", "open", "close"), calls);
    }

    @Test
    void failedCleanupQuarantinesLifecycleUntilExplicitOwnerRetry() {
        var first = new AtomicBoolean(true);
        var server = new Object();
        var failure = new IllegalStateException("close");
        var lifecycle = new ServerWorldLifecycle<Object>(s -> {}, s -> fail("not running"),
                () -> fail("not running"), () -> {
                    if (first.getAndSet(false)) throw failure;
                });
        lifecycle.start(server);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> lifecycle.stop(server)));
        assertThrows(IllegalStateException.class, () -> lifecycle.start(server));
        lifecycle.tick(server);
        lifecycle.requestSave();
        lifecycle.stop(server);
        lifecycle.start(server);
        lifecycle.stop(server);
    }

    @Test
    void startupAndCleanupFailuresAreRetainedAndReentrantEventsCannotTransition() {
        var owner = new AtomicReference<ServerWorldLifecycle<Object>>();
        var server = new Object();
        var open = new IllegalStateException("open");
        var close = new IllegalStateException("close");
        var first = new AtomicBoolean(true);
        var lifecycle = new ServerWorldLifecycle<Object>(s -> {
            owner.get().tick(s);
            owner.get().requestSave();
            assertThrows(IllegalStateException.class, () -> owner.get().stop(s));
            throw open;
        }, s -> fail("not running"), () -> fail("not running"), () -> {
            owner.get().tick(server);
            owner.get().requestSave();
            assertThrows(IllegalStateException.class, () -> owner.get().stop(server));
            if (first.getAndSet(false)) throw close;
        });
        owner.set(lifecycle);
        assertSame(open, assertThrows(IllegalStateException.class, () -> lifecycle.start(server)));
        assertArrayEquals(new Throwable[] {close}, open.getSuppressed());
        lifecycle.stop(server);
    }

    @Test
    void identicalStartupAndCleanupFailureIsNotSelfSuppressed() {
        var failure = new IllegalStateException("shared failure");
        var lifecycle = new ServerWorldLifecycle<Object>(s -> { throw failure; },
                s -> {}, () -> {}, () -> { throw failure; });
        assertSame(failure, assertThrows(IllegalStateException.class, () -> lifecycle.start(new Object())));
        assertEquals(0, failure.getSuppressed().length);
    }

    @Test
    void simulationStartupFailureAlsoClosesTheOpenedWorld() {
        var failure = new IllegalStateException("simulation");
        var simulation = new ServerSimulationLifecycle(() -> { throw failure; }, 1);
        var closed = new AtomicBoolean();
        var lifecycle = new ServerWorldLifecycle<Object>(simulation, s -> {}, s -> {},
                () -> {}, () -> closed.set(true));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> lifecycle.start(new Object())));
        assertTrue(closed.get());
    }
}
