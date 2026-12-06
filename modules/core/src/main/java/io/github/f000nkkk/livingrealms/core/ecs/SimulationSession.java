package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static java.util.Objects.requireNonNull;

/** One server's owner-confined resources. Borrowed objects must not be closed by consumers. */
public final class SimulationSession {

    private final MemoryBudget memory;
    private final MemoryScope scope;
    private final PartitionRegistry registry;
    private final SystemWorkerPool workers;
    private final SimulationRuntime runtime;
    private final int jobCapacity;
    private boolean stopping;
    private boolean closed;
    private boolean terminalFailure;

    private SimulationSession(MemoryBudget memory, MemoryScope scope, PartitionRegistry registry,
            SystemWorkerPool workers) {
        this.memory = memory;
        this.scope = scope;
        this.registry = registry;
        this.workers = workers;
        runtime = new SimulationRuntime(registry);
        jobCapacity = registry.backgroundCapacity();
    }

    /** Startup transfers no resources on failure. All allocation is on the server owner. */
    public static SimulationSession open(MemoryBudget memory, MemoryBackend backend,
            int directoryBytes, int partitions, int jobs, int workerCount, int queueCapacity) {
        var scope = new MemoryScope(requireNonNull(memory), backend);
        try {
            var arena = scope.allocateArena(directoryBytes).unwrapOrElse(error -> {
                throw new IllegalArgumentException("Directory allocation rejected: " + error);
            });
            var registry = PartitionRegistry.allocate(arena, partitions, jobs).unwrapOrElse(error -> {
                throw new IllegalArgumentException("Partition directory rejected: " + error);
            });
            var workers = new SystemWorkerPool(workerCount, queueCapacity);
            return new SimulationSession(memory, scope, registry, workers);
        } catch (RuntimeException | Error failure) {
            EcsStorage.rollbackCleanup(failure, scope::close);
            throw failure;
        }
    }

    public MemoryBudget memory() {
        scope.state();
        return memory;
    }

    public MemoryScope scope() {
        scope.state();
        return scope;
    }

    public PartitionRegistry registry() {
        scope.state();
        return registry;
    }

    public SystemWorkerPool workers() {
        scope.state();
        return workers;
    }

    public SimulationRuntime runtime() {
        scope.state();
        return runtime;
    }

    /** Explicit owner-side diagnostic sample, never required for a normal tick. */
    public SimulationSessionSnapshot snapshot() {
        scope.state();
        int registered = 0;
        int active = 0;
        int draining = 0;
        long entities = 0;
        long chunks = 0;
        int jobs = 0;
        if (!closed) {
            registered = registry.size();
            for (var ref : registry.snapshot()) {
                if (registry.storage(ref) instanceof Some<EcsStorage>(var attached)) {
                    if (attached.isDraining()) {
                        draining++;
                    } else {
                        active++;
                    }
                    entities += attached.size();
                    chunks += attached.chunkCount();
                }
            }
            jobs = registry.backgroundActiveCount();
        }
        return new SimulationSessionSnapshot(memory.snapshot(), registered, active, draining,
                entities, chunks, jobs, jobCapacity, workers.snapshot(), stopping, closed,
                closed ? terminalFailure : runtime.isFailed());
    }

    /** Stop admission, request cancellation and retire snapshots. Never waits. */
    public void beginStop() {
        scope.state();
        if (stopping) {
            return;
        }
        runtime.stop();
        stopping = true;
        for (var ref : registry.snapshot()) {
            registry.beginDrain(ref);
        }
        workers.shutdown();
    }

    /** Lifecycle-only wait, not a tick operation. Timeout never authorizes release. */
    public boolean awaitWorkers(long timeout, TimeUnit unit) throws InterruptedException {
        scope.state();
        if (!stopping) {
            throw new IllegalStateException("Session has not begun stopping");
        }
        return workers.awaitTermination(timeout, unit);
    }

    /**
     * Nonblocking drain. Nonempty stores must be saved and evacuated by their
     * owner; this method never silently discards citizens. Independent leases
     * can postpone closure even after the pool terminates.
     */
    public boolean pollStop() {
        scope.state();
        if (closed) {
            return true;
        }
        if (!stopping) {
            throw new IllegalStateException("Session has not begun stopping");
        }
        for (var ref : registry.snapshot()) {
            var store = registry.storage(ref);
            boolean ready = store.match(attached -> {
                if (!registry.pollDrain(ref) || attached.size() != 0) {
                    return false;
                }
                return registry.closeStorage(ref);
            }, () -> true);
            if (ready) {
                registry.unregister(ref);
            }
        }
        if (registry.size() != 0 || !workers.isTerminated()) {
            return false;
        }
        terminalFailure = runtime.isFailed();
        scope.close();
        closed = true;
        return true;
    }
}
