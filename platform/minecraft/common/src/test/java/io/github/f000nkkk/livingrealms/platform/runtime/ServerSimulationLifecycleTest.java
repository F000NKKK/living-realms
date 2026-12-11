package io.github.f000nkkk.livingrealms.platform.runtime;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.ecs.SimulationSession;
import io.github.f000nkkk.livingrealms.core.knowledge.ConstructionPalette;
import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementDispatch;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSession;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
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

    private static ShelterPlacementSession activeShelter(ShelterWorkReservations work,
            io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIo.Writer writer) {
        var order = new UUID(0, 1);
        var settlement = new UUID(0, 2);
        var worker = new UUID(0, 3);
        var approval = new Revision(1);
        var dimension = new NamespacedId("minecraft", "overworld");
        var origin = new BlockPoint(3, 64, 5);
        var stone = new NamespacedId("minecraft", "stone");
        var item = new NamespacedId("minecraft", "cobblestone");
        var family = new NamespacedId("livingrealms", "material/mineral");
        var geometry = ShelterPlan.create(origin, 5, 5, 3, new Cuboid(origin, new BlockPoint(7, 68, 9)))
                .ok().toOptional().orElseThrow();
        var pref = new MaterializedShelter.Preference(family, Set.of());
        var candidate = new ConstructionPalette.Candidate(stone, family, Set.of(
                new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof")), 96, true);
        var plan = MaterializedShelter.create(geometry, pref, pref, pref, List.of(candidate)).ok().toOptional().orElseThrow();
        var req = ShelterMaterialRequirements.resolve(plan, state -> some(new PlacementMaterialDemand.Cost(item, 2)),
                new MemoryBudget(64)).ok().toOptional().orElseThrow();
        assertTrue(work.reserve(order, settlement, worker, approval, dimension, req, ignored -> some(192)).isOk());
        var standing = plan.cellAt(0).point();
        var step = work.preview(order, worker, approval, standing).ok().toOptional().orElseThrow();
        var intent = new ShelterPlacementIntent(order, settlement, worker, approval, 0, dimension, standing,
                new NamespacedId("minecraft", "air"), stone, new BlockPoint(0, 64, 0), 0, item, 32, 2);
        var session = new ShelterPlacementSession(work);
        assertTrue(session.begin(step, intent, dimension, worker, approval, standing, writer).isOk());
        return session;
    }

    @Test
    void optInShelterIsTickedAndDrainedBeforeSimulationCloses() {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var requests = new java.util.concurrent.ConcurrentLinkedQueue<ShelterPlacementDispatch.Request>();
            var placement = activeShelter(work, request -> {
                requests.add(request);
                return ShelterPlacementDispatch.Persistence.DURABLE;
            });
            var lifecycle = new ServerSimulationLifecycle();
            assertThrows(IllegalStateException.class, () -> lifecycle.attachShelter(placement));
            lifecycle.start();
            lifecycle.attachShelter(placement);
            assertThrows(IllegalStateException.class, () -> lifecycle.attachShelter(placement));
            lifecycle.tick();
            var closed = new java.util.concurrent.atomic.AtomicBoolean();
            lifecycle.stop(() -> {
                assertTrue(placement.stopped());
                assertEquals(2, requests.size());
                assertTrue(closed.compareAndSet(false, true));
                assertThrows(IllegalStateException.class, () -> lifecycle.attachShelter(placement));
            });
            assertTrue(closed.get());
            assertTrue(placement.stopped());
            assertEquals(2, requests.size());
            assertTrue(requests.remove() instanceof ShelterPlacementDispatch.SaveIntent);
            assertTrue(requests.remove() instanceof ShelterPlacementDispatch.RemoveIntent);
            assertTrue(work.cancel(new UUID(0, 1)).isOk());
            lifecycle.start();
            lifecycle.stop();
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void recoveredCatalogDomainTransfersOwnershipAndClosesBeforeWorld(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var lifecycle = new ServerSimulationLifecycle();
        var catalog = directory.resolve("completed.lrbc");
        ServerSimulationLifecycle.ShelterRecovery recover = () ->
                io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.recoverCatalogDomain(
                        catalog, budget, MemoryBackend.HEAP, List.of(), List.of(),
                        (dimension, cell) -> { throw new AssertionError("unexpected world read"); },
                        item -> { throw new AssertionError("unexpected stock read"); });
        assertThrows(IllegalStateException.class, () -> lifecycle.attachRecoveredShelter(recover));
        lifecycle.start();
        assertThrows(java.io.IOException.class, () -> lifecycle.attachRecoveredShelter(recover));
        assertEquals(0, budget.reservedBytes());
        assertTrue(lifecycle.attachRecoveredShelter(() ->
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                        ShelterWorkReservations.Admission.CAPACITY))
                .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
        io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.saveCompletedCatalog(catalog, List.of());
        var handles = lifecycle.attachRecoveredShelter(() -> {
            assertThrows(IllegalStateException.class, lifecycle::stop);
            assertThrows(IllegalStateException.class, () -> lifecycle.attachRecoveredShelter(recover));
            return recover.recover();
        }).ok().toOptional().orElseThrow();
        assertEquals(ShelterWorkReservations.MEMORY_BYTES, budget.reservedBytes());
        assertTrue(handles.work().completedSnapshot().isEmpty());
        assertThrows(IllegalStateException.class, () -> lifecycle.attachRecoveredShelter(recover));
        lifecycle.tick();
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        lifecycle.stop(() -> {
            assertTrue(handles.placement().stopped());
            assertEquals(0, budget.reservedBytes());
            assertTrue(closed.compareAndSet(false, true));
        });
        assertTrue(closed.get());
        assertThrows(IllegalStateException.class, handles.work()::completedSnapshot);
        lifecycle.start();
        lifecycle.attachRecoveredShelter(recover).ok().toOptional().orElseThrow();
        lifecycle.stop();
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void explicitSaveNotificationDoesNotAuthorizeUnattachedOrGenericSession() {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var placement = activeShelter(work, request -> ShelterPlacementDispatch.Persistence.DURABLE);
            var lifecycle = new ServerSimulationLifecycle();
            var intent = new ShelterPlacementIntent(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                    new Revision(1), 0, new NamespacedId("minecraft", "overworld"), new BlockPoint(3, 64, 5),
                    new NamespacedId("minecraft", "air"), new NamespacedId("minecraft", "stone"),
                    new BlockPoint(0, 64, 0), 0, new NamespacedId("minecraft", "cobblestone"), 32, 2);
            var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(intent,
                    new io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder.Progress(1, 100,
                            io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder.Status.READY));
            var observation = some(new ShelterPlacementIntent.Observation(intent.desiredBlock(), intent.item(), intent.afterCount()));
            var coverage = new ShelterPlacementSaveCoverage(checkpoint,
                    Set.of(ShelterPlacementSaveCoverage.chunkAt(intent.dimension(), intent.target())), true);
            var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
            assertTrue(lifecycle.confirmShelterSaved(checkpoint, observation, coverage).isErrAnd(stale::equals));
            assertTrue(lifecycle.failShelterSaved(checkpoint).isErrAnd(stale::equals));
            lifecycle.start();
            lifecycle.attachShelter(placement);
            assertTrue(lifecycle.confirmShelterSaved(checkpoint, observation, coverage).isErrAnd(stale::equals));
            assertTrue(lifecycle.confirmShelterSaved(checkpoint, none(), coverage).isErrAnd(stale::equals));
            assertTrue(lifecycle.failShelterSaved(checkpoint).isErrAnd(stale::equals));
            lifecycle.stop();
            assertTrue(lifecycle.confirmShelterSaved(checkpoint, observation, coverage).isErrAnd(stale::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void unresolvedShelterStopRetainsSimulationAndRejectsRestart() {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var simulationBudget = new MemoryBudget(1024);
        var simulation = SimulationSession.open(simulationBudget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> simulation, 10);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var placement = activeShelter(work, request -> ShelterPlacementDispatch.Persistence.UNCERTAIN);
            lifecycle.start();
            lifecycle.attachShelter(placement);
            assertThrows(IllegalStateException.class, () -> lifecycle.stop(() -> { throw new AssertionError(); }));
            assertThrows(IllegalStateException.class, lifecycle::start);
            assertEquals(128, simulationBudget.reservedBytes());
            assertTrue(work.cancel(new UUID(0, 1)).isErr());
            assertThrows(IllegalStateException.class, lifecycle::stop);
        } finally {
            // Fixture cleanup after independently abandoning the simulated world.
            simulation.beginStop();
            try {
                assertTrue(simulation.awaitWorkers(10, TimeUnit.SECONDS));
                assertTrue(simulation.pollStop());
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        }
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, simulationBudget.reservedBytes());
    }

    @Test
    void worldCloseFailureStillDrainsSimulationAndIdleStopStillClosesWorld() {
        var budget = new MemoryBudget(1024);
        var simulation = SimulationSession.open(budget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> simulation, 10);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        lifecycle.stop(calls::incrementAndGet);
        assertEquals(1, calls.get());
        lifecycle.start();
        var failure = new IllegalStateException("world close fixture");
        org.junit.jupiter.api.Assertions.assertSame(failure, assertThrows(IllegalStateException.class,
                () -> lifecycle.stop(() -> { throw failure; })));
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> lifecycle.stop(null));
    }

    @Test
    void interruptedShelterDrainDoesNotCloseWorldOrDiscardSimulation() throws Exception {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var simulationBudget = new MemoryBudget(1024);
        var simulation = SimulationSession.open(simulationBudget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> simulation, 10);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var placement = activeShelter(work, request -> {
                if (request instanceof ShelterPlacementDispatch.SaveIntent) {
                    entered.countDown();
                    try {
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException failure) {
                        throw new AssertionError(failure);
                    }
                }
                return ShelterPlacementDispatch.Persistence.DURABLE;
            });
            lifecycle.start();
            lifecycle.attachShelter(placement);
            lifecycle.tick();
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Thread.currentThread().interrupt();
                try {
                    var failure = assertThrows(IllegalStateException.class,
                            () -> lifecycle.stop(() -> { throw new AssertionError(); }));
                    assertTrue(failure.getCause() instanceof InterruptedException);
                    assertTrue(Thread.currentThread().isInterrupted());
                } finally {
                    Thread.interrupted();
                }
                assertEquals(128, simulationBudget.reservedBytes());
                assertThrows(IllegalStateException.class, lifecycle::start);
            } finally {
                release.countDown();
            }
            lifecycle.stop(() -> assertTrue(placement.stopped()));
            assertEquals(0, simulationBudget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void shelterTimeoutKeepsWorldOpenUntilExplicitDrainAndRetry() throws Exception {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var simulationBudget = new MemoryBudget(1024);
        var simulation = SimulationSession.open(simulationBudget, MemoryBackend.HEAP, 128, 2, 1, 1, 1);
        var lifecycle = new ServerSimulationLifecycle(() -> simulation, 0);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var placement = activeShelter(work, request -> {
                if (request instanceof ShelterPlacementDispatch.SaveIntent) {
                    entered.countDown();
                    try {
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(failure);
                    }
                }
                return ShelterPlacementDispatch.Persistence.DURABLE;
            });
            lifecycle.start();
            lifecycle.attachShelter(placement);
            lifecycle.tick();
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var failure = assertThrows(IllegalStateException.class,
                        () -> lifecycle.stop(() -> { throw new AssertionError(); }));
                assertTrue(failure.getMessage().contains("Shelter persistence still live"));
                assertEquals(128, simulationBudget.reservedBytes());
                assertThrows(IllegalStateException.class, lifecycle::start);
                assertThrows(IllegalStateException.class, () -> lifecycle.attachShelter(placement));
            } finally {
                release.countDown();
            }
            var phase = io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Phase.READY;
            assertEquals(some(phase), placement.awaitPending().ok().toOptional().orElseThrow());
            lifecycle.tick(); // abort durable intent
            lifecycle.tick(); // issue removal
            assertEquals(some(io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Phase.RELEASED),
                    placement.awaitPending().ok().toOptional().orElseThrow());
            assertTrue(placement.stopped());
            // The simulation's zero timeout also requires workers to have exited.
            simulation.beginStop();
            assertTrue(simulation.awaitWorkers(10, TimeUnit.SECONDS));
            lifecycle.stop(() -> assertTrue(placement.stopped()));
            assertEquals(0, simulationBudget.reservedBytes());
            assertTrue(work.cancel(new UUID(0, 1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void reentrantNativeCallbackCannotTickOrCloseTheWorld() throws Exception {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var placement = activeShelter(work, request -> ShelterPlacementDispatch.Persistence.DURABLE);
            var lifecycle = new ServerSimulationLifecycle();
            lifecycle.start();
            lifecycle.attachShelter(placement);
            lifecycle.tick();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            // Observe the exact READY acknowledgement without making another native attempt.
            var result = placement.tick().ok().toOptional().orElseThrow();
            while (result.isNone() && System.nanoTime() < deadline) {
                Thread.yield();
                result = placement.tick().ok().toOptional().orElseThrow();
            }
            assertEquals(some(io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Phase.READY), result);
            var standing = new BlockPoint(3, 64, 5);
            assertTrue(placement.advance(new UUID(0, 3), new Revision(1), standing, (intent, step) -> {
                var tickFailure = assertThrows(IllegalStateException.class, lifecycle::tick);
                assertTrue(tickFailure.getMessage().contains("BUSY"));
                var stopFailure = assertThrows(IllegalStateException.class,
                        () -> lifecycle.stop(() -> { throw new AssertionError(); }));
                assertTrue(stopFailure.getMessage().contains("BUSY"));
                return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
            }).isOk());
            lifecycle.stop(() -> assertTrue(placement.stopped()));
            assertTrue(work.cancel(new UUID(0, 1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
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
        var worldFailure = new IllegalStateException("world close failed with a live store");
        org.junit.jupiter.api.Assertions.assertSame(worldFailure,
                assertThrows(IllegalStateException.class, () -> lifecycle.stop(() -> { throw worldFailure; })));
        assertEquals(1, worldFailure.getSuppressed().length);
        assertEquals("Simulation resources still live at server stop", worldFailure.getSuppressed()[0].getMessage());
        assertTrue(store.isLiveLocal(handle));
        assertTrue(store.destroyLocal(handle));
        lifecycle.stop();
        assertEquals(0, budget.reservedBytes());
    }
}
