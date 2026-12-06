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

import java.util.List;
import java.util.Map;
import java.util.Set;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.PreparedQuery;
import io.github.f000nkkk.livingrealms.core.ecs.QueryChunk;
import io.github.f000nkkk.livingrealms.core.ecs.QuerySpecification;
import io.github.f000nkkk.livingrealms.core.ecs.SequentialSystemExecutor;
import io.github.f000nkkk.livingrealms.core.ecs.SystemAccess;
import io.github.f000nkkk.livingrealms.core.ecs.SystemDependencyGraph;
import io.github.f000nkkk.livingrealms.core.ecs.SystemDescriptor;
import io.github.f000nkkk.livingrealms.core.ecs.SystemExecutionPlan;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static io.github.f000nkkk.livingrealms.foundation.benchmark.EcsBenchmarkFixture.*;

/** Compare direct dense writes and the same writes through the sequential tick plan. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsSystemBenchmark {

    private static final NamespacedId UPDATE = new NamespacedId("benchmark", "update");
    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    private EcsBenchmarkFixture fixture;

    private PreparedQuery query;
    private SequentialSystemExecutor executor;
    private long tick;

    @Setup
    public void setup() {
        fixture = new EcsBenchmarkFixture(backend, entities);
        var data = ArchetypeSignature.of(fixture.catalog(), List.of(POSITION));
        var empty = ArchetypeSignature.of(fixture.catalog(), List.of());
        query = fixture.store().prepareQuery(new QuerySpecification(data, empty, empty));
        var descriptor = new SystemDescriptor(UPDATE, new SystemAccess(data, data), Set.of());
        var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(fixture.catalog(), List.of(descriptor)));
        executor = new SequentialSystemExecutor(fixture.store(), plan,
                Map.of(UPDATE, (currentTick, storage) -> directUpdate()));
        if (query.count() != entities) {
            throw new IllegalStateException("System setup mismatch");
        }
    }

    @Benchmark
    public void directUpdate() {
        query.forEachChunk(EcsSystemBenchmark::updateChunk);
    }

    @Benchmark
    public int systemTick() {
        return executor.runTick(tick++);
    }

    // Swap the two coordinates: deterministic writes, no overflow after repeated sweeps.
    private static void updateChunk(QueryChunk chunk) {
        for (int row = 0; row < chunk.size(); row++) {
            int x = chunk.getInt(row, POSITION_ORDINAL, X_FIELD);
            int y = chunk.getInt(row, POSITION_ORDINAL, Y_FIELD);
            chunk.setInt(row, POSITION_ORDINAL, X_FIELD, y);
            chunk.setInt(row, POSITION_ORDINAL, Y_FIELD, x);
        }
    }

    @TearDown
    public void close() {
        try {
            if (fixture.store().size() != entities || fixture.readChecksum() != fixture.expectedChecksum()) {
                throw new IllegalStateException("System benchmark state mismatch");
            }
        } finally {
            fixture.close();
        }
    }
}
