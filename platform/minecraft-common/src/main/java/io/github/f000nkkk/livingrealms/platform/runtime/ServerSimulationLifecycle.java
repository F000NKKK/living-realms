package io.github.f000nkkk.livingrealms.platform.runtime;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static java.util.Objects.requireNonNull;

import io.github.f000nkkk.livingrealms.core.ecs.SimulationSession;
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
    }

    public void tick() {
        if (session != null) {
            session.runtime().tick(PARTITION_BUDGET, RESULT_BUDGET);
        }
    }

    /** Called at server stopping, never on a normal tick. Retain session on failure. */
    public void stop() {
        if (session == null) {
            return;
        }
        session.beginStop();
        try {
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
