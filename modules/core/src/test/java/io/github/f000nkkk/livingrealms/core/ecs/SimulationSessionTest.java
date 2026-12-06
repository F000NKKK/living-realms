package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SimulationSessionTest {

    private static final int MEMORY_BYTES = 4096;
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int PARTITIONS = 3;
    private static final int TIMEOUT = 10;
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "update");

    private static SimulationSession open(MemoryBudget budget, MemoryBackend backend) {
        return SimulationSession.open(budget, backend, DIRECTORY_BYTES, PARTITIONS, 2, 1, 2);
    }

    @Test
    void startupFailuresReleaseDirectoryReservations() {
        var budget = new MemoryBudget(MEMORY_BYTES);
        assertThrows(IllegalArgumentException.class, () -> SimulationSession.open(
                budget, MemoryBackend.HEAP, MEMORY_BYTES + 1, PARTITIONS, 2, 1, 2));
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalArgumentException.class, () -> SimulationSession.open(
                budget, MemoryBackend.HEAP, 1, PARTITIONS, 2, 1, 2));
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalArgumentException.class, () -> SimulationSession.open(
                budget, MemoryBackend.HEAP, DIRECTORY_BYTES, PARTITIONS, 2, 0, 2));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void shutdownPreservesCitizensAndLeasesUntilOwnerEvacuationAndWorkerExit() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var memory = new MemoryBudget(MEMORY_BYTES);
            var session = open(memory, backend);
            assertSame(memory, session.memory());
            assertEquals(MemoryScopeState.OPEN, session.scope().state());
            assertThrows(IllegalStateException.class, session::pollStop);
            assertThrows(IllegalStateException.class, () -> session.awaitWorkers(0, TimeUnit.SECONDS));
            var registry = session.registry();
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            var sig = ArchetypeSignature.of(catalog, List.of());
            var ref = registry.register(new NamespacedId("livingrealms", "a"))
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var unused = registry.register(new NamespacedId("livingrealms", "b"))
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var store = registry.openStorage(ref, memory, backend, STORE_BYTES, 2, catalog, STORE_LIMIT)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long handle = store.tryCreateLocal(new ArchetypeLayout(sig), 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var arena = session.scope().allocateArena(128).unwrapOrElse(error -> { throw new AssertionError(error); });
            var commands = store.allocateCommandBuffer(arena, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
            var descriptor = new SystemDescriptor(SYSTEM, new SystemAccess(sig, sig), Set.of());
            var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
            var runtime = session.runtime();
            runtime.bind(ref, plan, Map.of(SYSTEM, (tick, current) ->
                    assertThrows(IllegalStateException.class, session::beginStop)), commands);
            assertEquals(1, runtime.tick(1).completed().size());
            var background = registry.openBackground(ref, memory, backend, 1, session.workers(), 1);
            var source = session.scope().allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            source.set(0, 42);
            assertEquals(SnapshotPublishStatus.PUBLISHED, background.publisher().publish(Revision.INITIAL, source)
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
            var gate = new CountDownLatch(1);
            var started = new CountDownLatch(1);
            session.workers().execute(() -> {
                started.countDown();
                try {
                    assertTrue(gate.await(TIMEOUT, TimeUnit.SECONDS));
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(failure);
                }
            });
            try (var lease = background.publisher().tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); })) {
                assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                var task = new ParallelIntTask(new ParallelTaskKey(0, SYSTEM, 0), Revision.INITIAL,
                        (length, read) -> read.applyAsInt(0));
                background.jobs().trySubmit(task).unwrapOrElse(error -> { throw new AssertionError(error); });
                var active = session.snapshot();
                assertEquals(2, active.registeredPartitions());
                assertEquals(1, active.activePartitions());
                assertEquals(0, active.drainingPartitions());
                assertEquals(1, active.entities());
                assertEquals(1, active.chunks());
                assertEquals(1, active.trackedJobs());
                assertEquals(2, active.jobCapacity());
                assertEquals(1, active.workers().activeWorkers());
                assertEquals(1, active.workers().queuedTasks());
                assertEquals(0, active.workers().completedTasks());
                assertEquals(memory.snapshot(), active.memory());
                assertFalse(active.stopping());
                assertFalse(active.closed());
                assertFalse(active.failed());
                var foreign = new FutureTask<>(() -> assertThrows(WrongThreadException.class, session::beginStop));
                new Thread(foreign).start();
                foreign.get(TIMEOUT, TimeUnit.SECONDS);
                session.beginStop();
                session.beginStop();
                assertThrows(IllegalStateException.class, () -> runtime.tick(1));
                assertFalse(session.awaitWorkers(0, TimeUnit.SECONDS));
                assertFalse(session.pollStop());
                assertFalse(registry.isLive(unused));
                var draining = session.snapshot();
                assertTrue(draining.stopping());
                assertFalse(draining.closed());
                assertEquals(1, draining.registeredPartitions());
                assertEquals(0, draining.activePartitions());
                assertEquals(1, draining.drainingPartitions());
                assertEquals(1, draining.trackedJobs());
                assertEquals(1, draining.entities());
                assertTrue(store.isLiveLocal(handle));
                assertEquals(42, lease.lease().get(0));
                gate.countDown();
                assertTrue(session.awaitWorkers(TIMEOUT, TimeUnit.SECONDS));
                assertFalse(session.pollStop());
            } finally {
                gate.countDown();
                assertTrue(session.awaitWorkers(TIMEOUT, TimeUnit.SECONDS));
            }
            assertFalse(session.pollStop());
            assertTrue(store.destroyLocal(handle));
            assertTrue(session.pollStop());
            assertTrue(session.pollStop());
            session.beginStop();
            assertEquals(MemoryScopeState.CLOSED, session.scope().state());
            var closed = session.snapshot();
            assertTrue(closed.stopping());
            assertTrue(closed.closed());
            assertFalse(closed.failed());
            assertEquals(0, closed.registeredPartitions());
            assertEquals(0, closed.activePartitions());
            assertEquals(0, closed.drainingPartitions());
            assertEquals(0, closed.entities());
            assertEquals(0, closed.chunks());
            assertEquals(0, closed.trackedJobs());
            assertEquals(2, closed.jobCapacity());
            assertEquals(0, closed.workers().activeWorkers());
            assertEquals(0, closed.workers().queuedTasks());
            assertEquals(2, closed.workers().completedTasks());
            assertEquals(0, closed.memory().reservedBytes());
            assertEquals(0, closed.memory().activeReservations());
            assertEquals(memory.peakBytes(), closed.memory().peakBytes());
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void emptyDirectoryWaitsForOutstandingWorkerBeforeScopeRelease() throws Exception {
        var memory = new MemoryBudget(MEMORY_BYTES);
        var session = open(memory, MemoryBackend.HEAP);
        var gate = new CountDownLatch(1);
        session.workers().execute(() -> {
            try {
                assertTrue(gate.await(TIMEOUT, TimeUnit.SECONDS));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        });
        try {
            session.beginStop();
            assertFalse(session.pollStop());
            assertEquals(DIRECTORY_BYTES, memory.reservedBytes());
        } finally {
            gate.countDown();
            assertTrue(session.awaitWorkers(TIMEOUT, TimeUnit.SECONDS));
        }
        assertTrue(session.pollStop());
        assertEquals(0, memory.reservedBytes());
    }
}
