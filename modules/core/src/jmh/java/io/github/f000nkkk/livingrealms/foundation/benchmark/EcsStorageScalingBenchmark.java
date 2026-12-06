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

import java.util.Random;
import io.github.f000nkkk.livingrealms.core.ecs.ChunkReclamationPolicy;
import io.github.f000nkkk.livingrealms.core.ecs.RelocationStatus;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;

import static io.github.f000nkkk.livingrealms.foundation.benchmark.EcsBenchmarkFixture.*;

/** Whole-population storage cycles; each operation restores a valid steady state. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsStorageScalingBenchmark {

    private static final long SEED = 20261206L;
    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    private EcsBenchmarkFixture fixture;

    private int[] order;
    private long tick;
    private long initialBytes;
    private ChunkReclamationPolicy reclamation;

    @Setup
    public void setup() {
        fixture = new EcsBenchmarkFixture(backend, entities, true);
        initialBytes = fixture.reservedBytes();
        reclamation = new ChunkReclamationPolicy(0, 0, fixture.store().chunkCount());
        order = new int[entities];
        for (int i = 0; i < entities; i++) {
            order[i] = i;
        }
        var random = new Random(SEED);
        for (int i = entities - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int swap = order[i];
            order[i] = order[j];
            order[j] = swap;
        }
    }

    @Benchmark
    public long randomComponentRead() {
        long sum = 0;
        var store = fixture.store();
        var handles = fixture.handles();
        for (int index : order) {
            sum += store.getInt(handles[index], POSITION_ORDINAL, X_FIELD);
            sum += store.getInt(handles[index], POSITION_ORDINAL, Y_FIELD);
        }
        return sum;
    }

    /** Destroy all rows, reuse retained chunks and slots, initialize both fields. */
    @Benchmark
    public long warmLifecycle() {
        destroyAll();
        return createAll();
    }

    /** Same lifecycle but releases all empty chunks before allocating them again. */
    @Benchmark
    public long coldLifecycle() {
        destroyAll();
        int chunks = fixture.store().chunkCount();
        if (fixture.store().maintainEmptyChunks(tick++, reclamation) != chunks) {
            throw new IllegalStateException("Incomplete chunk reclamation");
        }
        return createAll();
    }

    /** Move each entity to tagged archetype and back, retaining its local handle. */
    @Benchmark
    public long structuralRoundTrip() {
        var store = fixture.store();
        for (long handle : fixture.handles()) {
            requireMoved(store.addComponent(handle, TAG_ORDINAL, CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
        }
        for (long handle : fixture.handles()) {
            requireMoved(store.removeComponent(handle, TAG_ORDINAL, CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
        }
        return fixture.readChecksum();
    }

    private static void requireMoved(RelocationStatus status) {
        if (status != RelocationStatus.MOVED) {
            throw new IllegalStateException("Unexpected structural outcome: " + status);
        }
    }

    private void destroyAll() {
        for (long handle : fixture.handles()) {
            if (!fixture.store().destroyLocal(handle)) {
                throw new IllegalStateException("Entity destruction failed");
            }
        }
    }

    private long createAll() {
        var store = fixture.store();
        var handles = fixture.handles();
        long sum = 0;
        for (int i = 0; i < handles.length; i++) {
            long previous = handles[i];
            long handle = store.tryCreateLocal(fixture.layout(), CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            if (handle == GenerationalSlots.NO_HANDLE || handle == previous) {
                throw new IllegalStateException("Entity recreation failed");
            }
            handles[i] = handle;
            store.setInt(handle, POSITION_ORDINAL, X_FIELD, i);
            store.setInt(handle, POSITION_ORDINAL, Y_FIELD, entities - i - 1);
            sum += handle;
        }
        return sum;
    }

    @TearDown
    public void close() {
        try {
            if (fixture.store().size() != entities || fixture.readChecksum() != fixture.expectedChecksum()
                    || fixture.reservedBytes() < initialBytes) {
                throw new IllegalStateException("Storage benchmark state mismatch");
            }
        } finally {
            fixture.close();
        }
    }
}
