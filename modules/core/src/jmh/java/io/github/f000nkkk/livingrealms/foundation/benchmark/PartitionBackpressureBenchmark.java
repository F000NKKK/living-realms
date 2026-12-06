package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.core.ecs.ParallelIntTask;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelJobRejection;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelSnapshotJob;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelTaskKey;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionWorkDistributor;
import io.github.f000nkkk.livingrealms.core.ecs.SystemWorkerPool;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.TearDown;

/** Stable saturation paths and a separate, deliberately end-to-end admission cycle. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class PartitionBackpressureBenchmark {

    public enum Scenario { GLOBAL_FULL, WORKER_FULL, ADMITTED_CYCLE }

    private static final int WORKERS = 1;
    private static final int QUEUE_CAPACITY = 1;
    private static final int TIMEOUT_SECONDS = 10;
    private static final long SATURATION_TICK = 1;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"1", "16", "64", "256", "1024"})
    public int partitions;

    @Param({"GLOBAL_FULL", "WORKER_FULL", "ADMITTED_CYCLE"})
    public Scenario scenario;

    private SystemWorkerPool pool;
    private PartitionBenchmarkFixture fixture;
    private CountDownLatch release;

    @Setup
    public void setup() throws InterruptedException {
        pool = new SystemWorkerPool(WORKERS, QUEUE_CAPACITY);
        fixture = new PartitionBenchmarkFixture(backend, partitions, pool);
        release = new CountDownLatch(1);
        try {
            if (scenario != Scenario.ADMITTED_CYCLE) {
                var started = new CountDownLatch(1);
                pool.execute(() -> {
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(failure);
                    }
                });
                if (!started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Worker gate did not start");
                }
                if (scenario == Scenario.GLOBAL_FULL) {
                    var first = fixture.offers().getFirst().partition();
                    var task = new ParallelIntTask(
                            new ParallelTaskKey(SATURATION_TICK, PartitionBenchmarkFixture.SYSTEM, 0),
                            Revision.INITIAL, (length, read) -> 0);
                    fixture.registry().dispatchBackground(
                            List.of(new PartitionWorkDistributor.Offer(first, task)), 1)
                            .getFirst().outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
                } else {
                    pool.execute(() -> {});
                }
            }
            // Outside measurement: verify the configured path before the trial.
            dispatchCycle();
        } catch (RuntimeException | Error | InterruptedException failure) {
            close();
            throw failure;
        } catch (Exception failure) {
            close();
            throw new IllegalStateException(failure);
        }
    }

    /**
     * Full sweep. Saturated modes do not wait. ADMITTED_CYCLE includes worker
     * scheduling, successful empty snapshot outcome, actual exit and reaping;
     * it is not a measurement of owner-only dispatch or game tick latency.
     */
    @Benchmark
    public List<PartitionWorkDistributor.Dispatch> dispatchCycle() throws Exception {
        var registry = fixture.registry();
        var results = registry.dispatchBackground(fixture.offers(), partitions);
        int accepted = 0;
        ParallelSnapshotJob job = null;
        for (var result : results) {
            if (result.outcome().isOk()) {
                accepted++;
                job = result.outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
            } else {
                var expected = scenario == Scenario.WORKER_FULL
                        ? ParallelJobRejection.WORKER_REJECTED : ParallelJobRejection.GLOBAL_FULL;
                if (!result.outcome().isErrAnd(error -> error == expected)) {
                    throw new IllegalStateException("Unexpected admission outcome: " + result.outcome());
                }
            }
        }
        if (scenario == Scenario.ADMITTED_CYCLE) {
            if (accepted != 1 || job == null || registry.backgroundActiveCount() != 1) {
                throw new IllegalStateException("Expected one admitted job");
            }
            if (!job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isNone()) {
                throw new IllegalStateException("Unexpected snapshot");
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
                LockSupport.parkNanos(1);
            }
            if (!job.isQuiescent() || registry.reapBackgroundJobs() != 1
                    || registry.backgroundActiveCount() != 0) {
                throw new IllegalStateException("Admitted job did not release its slot");
            }
        } else {
            int occupied = scenario == Scenario.GLOBAL_FULL ? 1 : 0;
            if (accepted != 0 || registry.backgroundActiveCount() != occupied) {
                throw new IllegalStateException("Unexpected saturation accounting");
            }
        }
        return results;
    }

    @TearDown
    public void close() throws InterruptedException {
        release.countDown();
        pool.shutdown();
        if (!pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Worker pool did not terminate");
        }
        fixture.close();
    }
}
