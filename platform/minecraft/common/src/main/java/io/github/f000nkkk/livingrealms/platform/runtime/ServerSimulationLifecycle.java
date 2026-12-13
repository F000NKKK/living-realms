package io.github.f000nkkk.livingrealms.platform.runtime;

import java.io.IOException;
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
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;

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
    private ShelterWorkReservations ownedShelterWork;
    private boolean recoveringShelter;
    private boolean stopping;

    public ServerSimulationLifecycle() {
        this(() -> SimulationSession.open(ProcessMemoryBudget.child(MEMORY_BYTES), MemoryBackend.HEAP,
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
        requireShelterAttachment();
        shelter = placement;
    }

    /** Trusted cold recovery under host-controlled native and logical exclusion. */
    @FunctionalInterface
    public interface ShelterRecovery {
        Result<ShelterWorkReservations, ShelterWorkReservations.Failure> recover() throws IOException;
    }

    /** Owner-confined handles; the lifecycle owns and closes the work domain. */
    public record RecoveredShelter(ShelterWorkReservations work, ShelterPlacementSession placement) {}

    /**
     * Explicit startup-only admission after start(), before enabling gameplay.
     * The caller authenticates all records and supplies the cold recovery gate
     * under exclusion. A successful result transfers exclusive lifecycle
     * ownership of the recovered domain; callers must not close it themselves.
     * Failure leaves no attachment and permits an explicit retry. No loader
     * currently invokes this automatically; no native save or replay authority.
     */
    public Result<RecoveredShelter, ShelterWorkReservations.Failure> attachRecoveredShelter(
            ShelterRecovery recovery) throws IOException {
        requireNonNull(recovery);
        requireShelterAttachment();
        recoveringShelter = true;
        try {
            return requireNonNull(recovery.recover()).map(work -> {
                var placement = new ShelterPlacementSession(work);
                var handles = new RecoveredShelter(work, placement);
                ownedShelterWork = work;
                shelter = placement;
                return handles;
            });
        } finally {
            recoveringShelter = false;
        }
    }

    private void requireShelterAttachment() {
        if (session == null || stopping || shelter != null || recoveringShelter) {
            throw new IllegalStateException("Shelter attachment requires an unoccupied running server");
        }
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
        // Only a clean drain permits releasing a domain transferred by recovery.
        // On a failed drain both the placement and the owned work remain attached.
        if (ownedShelterWork != null) {
            ownedShelterWork.close();
            ownedShelterWork = null;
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
        if (recoveringShelter) throw new IllegalStateException("Cannot stop during shelter recovery");
        stopping = true;
        try {
            stopShelter();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping shelter placement", failure);
        }
        try {
            closeWorld.run();
        } catch (RuntimeException | Error failure) {
            try {
                stopSimulation();
            } catch (RuntimeException | Error cleanup) {
                suppressCleanup(failure, cleanup);
            }
            throw failure;
        }
        stopSimulation();
    }

    // Shared by world and simulation shutdown; Throwable forbids self-suppression.
    static void suppressCleanup(Throwable failure, Throwable cleanup) {
        if (cleanup != failure) failure.addSuppressed(cleanup);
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
