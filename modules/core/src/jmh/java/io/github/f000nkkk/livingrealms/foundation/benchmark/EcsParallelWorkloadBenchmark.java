package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.core.ecs.ParallelIntTask;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelMergeStatus;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelResultAdmission;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelResultBatch;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelSnapshotJob;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelTaskKey;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionBackground;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionWorkDistributor;
import io.github.f000nkkk.livingrealms.core.ecs.SystemWorkerPool;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;

import static io.github.f000nkkk.livingrealms.foundation.benchmark.EcsBenchmarkFixture.*;

/** Scalar reference reduction, worker reduction and full capture/publish/reduce cycle. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsParallelWorkloadBenchmark {

    private static final int PARTITIONS = 4;
    private static final int TIMEOUT_SECONDS = 10;
    private static final NamespacedId REDUCE = new NamespacedId("benchmark", "reduce");
    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    @Param({"1", "4"})
    public int workers;

    private EcsDistributedFixture fixture;
    private SystemWorkerPool pool;
    private List<PartitionBackground> backgrounds;
    private IntColumn source;
    private long[][] handles;
    private long revision;
    private long tick;
    private long expected;
    private long merged;
    private long steadyBytes;

    @Setup
    public void setup() {
        int length = entities / PARTITIONS;
        long sourceBytes = (long) length * Integer.BYTES;
        fixture = new EcsDistributedFixture(backend, PARTITIONS, length, PARTITIONS,
                (PARTITIONS + 2L) * sourceBytes);
        pool = new SystemWorkerPool(workers, PARTITIONS);
        var attached = new ArrayList<PartitionBackground>(PARTITIONS);
        source = fixture.scope.allocateIntArray(length).unwrapOrElse(error -> { throw new AssertionError(error); });
        handles = new long[PARTITIONS][length];
        for (int part = 0; part < PARTITIONS; part++) {
            attached.add(fixture.registry.openBackground(fixture.refs.get(part), fixture.memory,
                    backend, 1, pool, 1));
            for (int i = 0; i < length; i++) {
                handles[part][i] = fixture.create(part, part * length + i, entities);
            }
        }
        backgrounds = List.copyOf(attached);
        expected = (long) entities * (entities - 1) / 2;
        publish();
        steadyBytes = fixture.memory.reservedBytes();
        if (serialReduction() != expected) {
            throw new IllegalStateException("Snapshot initialization mismatch");
        }
    }

    private void publish() {
        var next = new Revision(revision++);
        for (int part = 0; part < PARTITIONS; part++) {
            var store = fixture.stores.get(part);
            for (int i = 0; i < handles[part].length; i++) {
                source.set(i, store.getInt(handles[part][i], POSITION_ORDINAL, X_FIELD));
            }
            var publisher = backgrounds.get(part).publisher();
            var status = publisher.publish(next, source).unwrapOrElse(error -> { throw new AssertionError(error); });
            if (status != SnapshotPublishStatus.PUBLISHED) {
                throw new IllegalStateException("Publication rejected: " + status);
            }
            publisher.reclaimReady();
        }
    }

    @Benchmark
    public long serialReduction() {
        long sum = 0;
        for (var background : backgrounds) {
            try (var lease = background.publisher().tryBorrow()
                    .unwrapOrElse(() -> { throw new AssertionError(); })) {
                for (int i = 0; i < lease.lease().length(); i++) {
                    sum += lease.lease().get(i);
                }
            }
        }
        return sum;
    }

    @Benchmark
    public long publishAndReduce() throws Exception {
        publish();
        return parallelReduction();
    }

    @Benchmark
    public long parallelReduction() throws Exception {
        long currentTick = tick++;
        var current = new Revision(revision - 1);
        var offers = new ArrayList<PartitionWorkDistributor.Offer>(PARTITIONS);
        var batches = new ParallelResultBatch[PARTITIONS];
        for (int part = 0; part < PARTITIONS; part++) {
            var key = new ParallelTaskKey(currentTick, REDUCE, part);
            batches[part] = new ParallelResultBatch(backgrounds.get(part).publisher(), current,
                    currentTick, List.of(key));
            var task = new ParallelIntTask(key, current, (length, read) -> {
                long sum = 0;
                for (int i = 0; i < length; i++) {
                    sum += read.applyAsInt(i);
                }
                return sum;
            });
            offers.add(new PartitionWorkDistributor.Offer(fixture.refs.get(part), task));
        }
        var dispatched = fixture.registry.dispatchBackground(offers, PARTITIONS);
        if (dispatched.size() != PARTITIONS || fixture.registry.backgroundActiveCount() != PARTITIONS) {
            throw new IllegalStateException("Incomplete dispatch");
        }
        merged = 0;
        for (var dispatch : dispatched) {
            var job = dispatch.outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
            job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            awaitExit(job);
            var batch = batches[job.key().partition()];
            if (batch.admitJob(job) != ParallelResultAdmission.ACCEPTED
                    || batch.merge(values -> merged += values.getFirst().value()) != ParallelMergeStatus.MERGED) {
                throw new IllegalStateException("Result merge rejected");
            }
        }
        if (fixture.registry.reapBackgroundJobs() != PARTITIONS || fixture.registry.backgroundActiveCount() != 0
                || merged != expected || fixture.memory.reservedBytes() != steadyBytes) {
            throw new IllegalStateException("Parallel reduction invariant failed");
        }
        return merged;
    }

    private static void awaitExit(ParallelSnapshotJob job) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(1);
        }
        if (!job.isQuiescent()) {
            throw new IllegalStateException("Worker exit timed out");
        }
    }

    @TearDown
    public void close() throws InterruptedException {
        pool.shutdown();
        if (!pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Workers did not terminate");
        }
        try {
            if (serialReduction() != expected) {
                throw new IllegalStateException("Final snapshot checksum mismatch");
            }
        } finally {
            for (int part = 0; part < PARTITIONS; part++) {
                for (long handle : handles[part]) {
                    if (!fixture.stores.get(part).destroyLocal(handle)) {
                        throw new IllegalStateException("Entity cleanup failed");
                    }
                }
            }
            fixture.close();
        }
    }
}
