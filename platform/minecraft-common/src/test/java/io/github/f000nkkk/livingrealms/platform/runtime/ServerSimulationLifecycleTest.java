package io.github.f000nkkk.livingrealms.platform.runtime;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.ecs.SimulationSession;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ServerSimulationLifecycleTest {

    @Test
    void defaultLifecycleRestartsAfterCleanStop() {
        var lifecycle = new ServerSimulationLifecycle();
        lifecycle.tick();
        lifecycle.stop();
        lifecycle.start();
        assertThrows(IllegalStateException.class, lifecycle::start);
        lifecycle.tick();
        lifecycle.stop();
        lifecycle.stop();
        lifecycle.start();
        lifecycle.tick();
        lifecycle.stop();
    }

    @Test
    void stoppingTimeoutRetainsSessionAndAllowsExplicitRetry() throws Exception {
        var budget = new MemoryBudget(1024);
        var session = SimulationSession.open(budget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> session, 0);
        lifecycle.start();
        var gate = new CountDownLatch(1);
        session.workers().execute(() -> {
            try {
                assertTrue(gate.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        });
        try {
            assertThrows(IllegalStateException.class, lifecycle::stop);
            assertEquals(128, budget.reservedBytes());
            assertThrows(IllegalStateException.class, lifecycle::start);
        } finally {
            gate.countDown();
            assertTrue(session.awaitWorkers(10, TimeUnit.SECONDS));
        }
        lifecycle.stop();
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void interruptedPositiveShutdownWaitPreservesCauseAndSession() throws Exception {
        var budget = new MemoryBudget(1024);
        var session = SimulationSession.open(budget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> session, 10);
        lifecycle.start();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        session.workers().execute(() -> {
            entered.countDown();
            try {
                assertTrue(release.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        });
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS));
            Thread.currentThread().interrupt();
            try {
                var failure = assertThrows(IllegalStateException.class, lifecycle::stop);
                assertTrue(failure.getCause() instanceof InterruptedException);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertEquals(128, budget.reservedBytes());
            assertThrows(IllegalStateException.class, lifecycle::start);
        } finally {
            release.countDown();
            assertTrue(session.awaitWorkers(10, TimeUnit.SECONDS));
        }
        lifecycle.stop();
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void terminatedWorkersDoNotAuthorizeReleasingLiveStore() {
        var budget = new MemoryBudget(1024);
        var session = SimulationSession.open(budget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> session, 10);
        lifecycle.start();
        var catalog = new io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry.Builder()
                .build(io.github.f000nkkk.livingrealms.foundation.identity.Revision.INITIAL);
        var registry = session.registry();
        var ref = registry.register(new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("test", "a"))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var store = registry.openStorage(ref, budget, MemoryBackend.HEAP, 512, 2, catalog, 768)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var layout = new io.github.f000nkkk.livingrealms.core.ecs.ArchetypeLayout(
                io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature.of(catalog, java.util.List.of()));
        long handle = store.tryCreateLocal(layout, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertThrows(IllegalStateException.class, lifecycle::stop);
        assertTrue(store.isLiveLocal(handle));
        assertTrue(store.destroyLocal(handle));
        lifecycle.stop();
        assertEquals(0, budget.reservedBytes());
    }
}
