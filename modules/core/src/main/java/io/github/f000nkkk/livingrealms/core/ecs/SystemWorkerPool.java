package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Dedicated bounded CPU executor for detached simulation work. No caller-runs,
 * implicit common pool or silent task dropping. Tasks own their worker resources.
 */
public final class SystemWorkerPool implements Executor {

    private static final String THREAD_PREFIX = "living-realms-ecs-";
    private final ThreadPoolExecutor executor;

    public SystemWorkerPool(int workers, int queueCapacity) {
        if (workers <= 0) {
            throw new IllegalArgumentException("Worker count must be positive");
        }
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("Queue capacity must be positive");
        }
        executor = new ThreadPoolExecutor(workers, workers, 0L, TimeUnit.NANOSECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                Thread.ofPlatform().name(THREAD_PREFIX, 0L).factory(),
                new ThreadPoolExecutor.AbortPolicy());
    }

    /** Throws RejectedExecutionException when saturated or shutting down. Never waits for queue space. */
    @Override
    public void execute(Runnable task) {
        executor.execute(task);
    }

    /** Stops admission without waiting; accepted tasks are allowed to finish. */
    public void shutdown() {
        executor.shutdown();
    }

    /** Observational only: executor counters may change between individual reads. */
    public WorkerPoolSnapshot snapshot() {
        return new WorkerPoolSnapshot(executor.getActiveCount(), executor.getQueue().size(),
                executor.getCompletedTaskCount());
    }

    public boolean isTerminated() {
        return executor.isTerminated();
    }

    /**
     * Lifecycle-only wait for worker quiescence. Never invoke on the game tick
     * thread. A false result does not authorize reclaiming worker resources.
     */
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return executor.awaitTermination(timeout, unit);
    }
}
