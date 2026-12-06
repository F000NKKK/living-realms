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

import io.github.f000nkkk.livingrealms.core.ecs.ChunkReclamationPolicy;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;

import static io.github.f000nkkk.livingrealms.foundation.benchmark.EcsBenchmarkFixture.*;

/** One population moves across two stores; next invocation reverses the direction. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsMigrationBenchmark {

    private static final int PARTITIONS = 2;
    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    private EcsDistributedFixture fixture;
    private EntityRef[] citizens;
    private int owner;
    private long tick;
    private long populatedBytes;
    private long bothPopulatedBytes;
    private ChunkReclamationPolicy reclamation;

    @Setup
    public void setup() {
        fixture = new EcsDistributedFixture(backend, PARTITIONS, entities, 1, 0);
        citizens = new EntityRef[entities];
        long baseline = fixture.memory.reservedBytes();
        var store = fixture.stores.getFirst();
        for (int i = 0; i < entities; i++) {
            long handle = fixture.create(0, i, entities);
            citizens[i] = store.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
        }
        populatedBytes = fixture.memory.reservedBytes();
        bothPopulatedBytes = populatedBytes + (populatedBytes - baseline);
        reclamation = new ChunkReclamationPolicy(0, 0, store.chunkCount());
        // Establish both retained chunk sets before warm measurements; cold
        // explicitly reclaims the empty set during its first measured cycle.
        movePopulation();
        verify();
    }

    @Benchmark
    public int warmMigration() {
        int moved = movePopulation();
        if (fixture.memory.reservedBytes() != bothPopulatedBytes) {
            throw new IllegalStateException("Warm migration allocated unexpected chunks");
        }
        return moved;
    }

    /** Reclaim the empty destination first, then allocate its chunks through migration. */
    @Benchmark
    public int coldMigration() {
        var destination = fixture.stores.get(1 - owner);
        int chunks = destination.chunkCount();
        if (destination.maintainEmptyChunks(tick++, reclamation) != chunks
                || fixture.memory.reservedBytes() != populatedBytes) {
            throw new IllegalStateException("Cold migration reclamation mismatch");
        }
        int moved = movePopulation();
        if (fixture.memory.reservedBytes() != bothPopulatedBytes) {
            throw new IllegalStateException("Cold migration reservation mismatch");
        }
        return moved;
    }

    private int movePopulation() {
        int next = 1 - owner;
        var ref = fixture.refs.get(next);
        for (int i = 0; i < citizens.length; i++) {
            citizens[i] = fixture.registry.migrate(citizens[i], ref, CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
        }
        owner = next;
        return citizens.length;
    }

    private void verify() {
        var store = fixture.stores.get(owner);
        if (store.size() != entities || fixture.stores.get(1 - owner).size() != 0) {
            throw new IllegalStateException("Population mismatch");
        }
        for (int i = 0; i < citizens.length; i++) {
            var citizen = citizens[i];
            if (!fixture.registry.route(citizen).isSomeAnd(fixture.refs.get(owner)::equals)
                    || store.getInt(citizen.handle(), POSITION_ORDINAL, X_FIELD) != i
                    || store.getInt(citizen.handle(), POSITION_ORDINAL, Y_FIELD) != entities - i - 1) {
                throw new IllegalStateException("Migrated payload mismatch");
            }
        }
    }

    @TearDown
    public void close() {
        try {
            verify();
        } finally {
            for (var citizen : citizens) {
                var ref = fixture.registry.route(citizen).unwrapOrElse(() -> { throw new AssertionError(); });
                var store = fixture.registry.storage(ref).unwrapOrElse(() -> { throw new AssertionError(); });
                if (!store.destroyLocal(citizen.handle())) {
                    throw new IllegalStateException("Entity cleanup failed");
                }
            }
            fixture.close();
        }
    }
}
