package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** A worker-owned scratch scope, allocated once and reused by synchronous tasks. */
public final class WorkerScratch implements AutoCloseable {

    private final MemoryScope scope;
    private final LinearAllocator allocator;
    private boolean running;

    private WorkerScratch(MemoryScope scope, LinearAllocator allocator) {
        this.scope = scope;
        this.allocator = allocator;
    }

    public static Result<WorkerScratch, MemoryError> open(
            MemoryBudget budget, MemoryBackend backend, int capacityBytes) {
        return open(budget, backend, capacityBytes, WorkerScratch::new);
    }

    static Result<WorkerScratch, MemoryError> open(MemoryBudget budget, MemoryBackend backend,
            int capacityBytes, java.util.function.BiFunction<MemoryScope, LinearAllocator, WorkerScratch> factory) {
        var scope = new MemoryScope(budget, backend);
        try {
            return scope.allocateScratch(capacityBytes).match(allocator -> ok(requireNonNull(factory.apply(scope, allocator))),
                    error -> {
                        scope.close();
                        return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(error);
                    });
        } catch (RuntimeException | Error failure) {
            scope.close();
            throw failure;
        }
    }

    /** Tasks must not publish borrowed scratch data as durable results. */
    public <T> T run(java.util.function.Function<LinearAllocator, T> task) {
        requireNonNull(task);
        allocator.generation();
        if (running) {
            throw new IllegalStateException("Scratch task already running");
        }
        running = true;
        try {
            return task.apply(allocator);
        } finally {
            try {
                allocator.reset();
            } finally {
                running = false;
            }
        }
    }

    public int capacityBytes() {
        return allocator.capacityBytes();
    }

    @Override
    public void close() {
        scope.state();
        if (running) {
            throw new IllegalStateException("Cannot close active worker scratch");
        }
        scope.close();
    }
}
