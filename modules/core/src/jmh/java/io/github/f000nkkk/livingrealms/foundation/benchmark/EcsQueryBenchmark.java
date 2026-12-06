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
import java.util.function.Consumer;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.PreparedQuery;
import io.github.f000nkkk.livingrealms.core.ecs.QueryChunk;
import io.github.f000nkkk.livingrealms.core.ecs.QuerySpecification;

import static io.github.f000nkkk.livingrealms.foundation.benchmark.EcsBenchmarkFixture.*;

/** Compare cold directory scans, cached query plans and dense chunk traversal. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsQueryBenchmark {

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    private EcsBenchmarkFixture fixture;

    private QuerySpecification specification;
    private PreparedQuery prepared;
    private long[] output;
    private long checksum;
    private final Consumer<QueryChunk> reader = this::readChunk;

    @Setup
    public void setup() {
        fixture = new EcsBenchmarkFixture(backend, entities);
        var data = ArchetypeSignature.of(fixture.catalog(), List.of(POSITION));
        var empty = ArchetypeSignature.of(fixture.catalog(), List.of());
        specification = new QuerySpecification(data, empty, empty);
        prepared = fixture.store().prepareQuery(specification);
        output = new long[entities];
        if (prepared.count() != entities || traverse() != fixture.expectedChecksum()) {
            throw new IllegalStateException("Query setup mismatch");
        }
    }

    @Benchmark
    public int directoryCount() {
        return fixture.store().countMatching(specification);
    }

    @Benchmark
    public int preparedCount() {
        return prepared.count();
    }

    @Benchmark
    public int preparedCopy() {
        return prepared.copyHandles(output, 0);
    }

    @Benchmark
    public long traverse() {
        checksum = 0;
        prepared.forEachChunk(reader);
        return checksum;
    }

    private void readChunk(QueryChunk chunk) {
        for (int row = 0; row < chunk.size(); row++) {
            checksum += chunk.getInt(row, POSITION_ORDINAL, X_FIELD);
            checksum += chunk.getInt(row, POSITION_ORDINAL, Y_FIELD);
        }
    }

    @TearDown
    public void close() {
        try {
            if (prepared.count() != entities || traverse() != fixture.expectedChecksum()) {
                throw new IllegalStateException("Query benchmark state mismatch");
            }
        } finally {
            fixture.close();
        }
    }
}
