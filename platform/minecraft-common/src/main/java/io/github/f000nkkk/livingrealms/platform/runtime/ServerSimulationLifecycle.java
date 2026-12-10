package io.github.f000nkkk.livingrealms.platform.runtime;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static java.util.Objects.requireNonNull;

import io.github.f000nkkk.livingrealms.core.ecs.SimulationSession;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSession;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

/** Shared server-thread lifecycle for all three loaders; no Minecraft types in common. */
public final class ServerSimulationLifecycle {

    // Provisional empty-session defaults, not measured production colony limits.
    private static final long MEMORY_BYTES = 64L * 1024 * 1024;
    private static final int DIRECTORY_BYTES = 4096;
    private static final int PARTITIONS = 64;
    private static final int JOBS = 16;
    private static final int WORKERS = 2;
    private static final int QUEUE_CAPACITY = 16;
    private static final int PARTITION_BUDGET = 8;
    private static final int RESULT_BUDGET = 16;
    private static final int STOP_TIMEOUT_SECONDS = 10;

    private final Supplier<SimulationSession> factory;
    private final int stopTimeoutSeconds;
    private SimulationSession session;
    private ShelterPlacementSession shelter;
    private boolean stopping;

    public ServerSimulationLifecycle() {
        this(() -> SimulationSession.open(new MemoryBudget(MEMORY_BYTES), MemoryBackend.HEAP,
                DIRECTORY_BYTES, PARTITIONS, JOBS, WORKERS, QUEUE_CAPACITY), STOP_TIMEOUT_SECONDS);
    }

    ServerSimulationLifecycle(Supplier<SimulationSession> factory, int stopTimeoutSeconds) {
        this.factory = requireNonNull(factory);
        this.stopTimeoutSeconds = stopTimeoutSeconds;
    }

    public void start() {
        if (session != null) {
            throw new IllegalStateException("Server simulation session already exists");
        }
        session = requireNonNull(factory.get());
        stopping = false;
    }

    /**
     * Explicit opt-in only. The host must keep its authenticated reservation
     * domain, physical exclusion and durability port alive until stop succeeds.
     * No loader currently admits this attachment for live construction.
     */
    public void attachShelter(ShelterPlacementSession placement) {
        requireNonNull(placement);
        if (session == null || stopping || shelter != null) {
            throw new IllegalStateException("Shelter attachment requires an unoccupied running server");
        }
        shelter = placement;
    }

    /**
     * Explicit notification from a trusted native save authority, never the
     * generic level-save event. The authority must independently establish
     * physical/logical durability and read the exact target and source slot
     * while exclusion remains held. No file or Minecraft I/O occurs here.
     */
    public Result<Boolean, ShelterWorkReservations.Failure> confirmShelterSaved(
            ShelterWorkReservations.AppliedCheckpoint checkpoint,
            Option<ShelterPlacementIntent.Observation> observation,
            ShelterPlacementSaveCoverage coverage) {
        requireNonNull(checkpoint);
        requireNonNull(observation);
        requireNonNull(coverage);
        if (shelter == null) {
            return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
        }
        return shelter.confirmSaved(checkpoint, observation, coverage);
    }

    /** Definitive native save failure for the exact unconfirmed placement. */
    public Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> failShelterSaved(
            ShelterWorkReservations.AppliedCheckpoint checkpoint) {
        requireNonNull(checkpoint);
        if (shelter == null) {
            return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
        }
        return shelter.failSaved(checkpoint);
    }

    public void tick() {
        if (session != null) {
            session.runtime().tick(PARTITION_BUDGET, RESULT_BUDGET);
            if (shelter != null) {
                requirePlacement(shelter.tick());
            }
        }
    }

    /**
     * Shutdown-only bounded polling. Never wait indefinitely for a lost I/O
     * completion or declare an unresolved transaction clean. Keep the attached
     * session on failure so a host can explicitly retry or reconcile it.
     */
    private void stopShelter() throws InterruptedException {
        if (shelter == null) {
            return;
        }
        requirePlacement(shelter.beginStop());
        long start = System.nanoTime();
        long timeout = TimeUnit.SECONDS.toNanos(stopTimeoutSeconds);
        while (!shelter.stopped()) {
            var phase = requirePlacement(shelter.tick());
            if (phase.isSomeAnd(value -> value == ShelterPlacementProtocol.Phase.QUARANTINED)) {
                throw new IllegalStateException("Shelter transaction requires reconciliation at server stop");
            }
            if (!shelter.stopped()) {
                long remaining = timeout - (System.nanoTime() - start);
                if (remaining <= 0) {
                    throw new IllegalStateException("Shelter persistence still live at server stop");
                }
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(1)));
            }
        }
        shelter = null;
    }

    private static <T> T requirePlacement(Result<T, ShelterWorkReservations.Failure> result) {
        return result.unwrapOrElse(failure -> {
            throw new IllegalStateException("Shelter lifecycle operation rejected: " + failure);
        });
    }

    /** Called at server stopping, never on a normal tick. Retain session on failure. */
    public void stop() {
        stop(() -> {});
    }

    /**
     * All loaders use the same ordering: stop placement while world resources
     * are still available, then close the world and finally drain simulation.
     * A failed placement drain must not invoke world cleanup. The world
     * callback is responsible for its own idempotence on explicit retry.
     */
    public void stop(Runnable closeWorld) {
        requireNonNull(closeWorld);
        stopping = true;
        try {
            stopShelter();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping shelter placement", failure);
        }
        try {
            closeWorld.run();
        } finally {
            stopSimulation();
        }
    }

    private void stopSimulation() {
        if (session == null) {
            return;
        }
        try {
            session.beginStop();
            if (!session.awaitWorkers(stopTimeoutSeconds, TimeUnit.SECONDS) || !session.pollStop()) {
                throw new IllegalStateException("Simulation resources still live at server stop");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping simulation", failure);
        }
        session = null;
    }
}
