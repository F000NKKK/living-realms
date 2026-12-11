package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import io.github.f000nkkk.livingrealms.core.ecs.*;
import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.*;
import org.openjdk.jmh.annotations.*;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** End-to-end dense ECS query updates, including real chunk traversal. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsVectorBenchmark {
    @Param({"SCALAR", "VECTOR"})
    public FloatKernels.Mode kernel;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"1000", "10000", "100000"})
    public int entities;

    @Param({"256", "1024"})
    public int chunkCapacity;

    private MemoryBudget budget;
    private EcsStorage store;
    private PreparedQuery query;
    private long last;
    private final Consumer<QueryChunk> add = chunk -> chunk.addFloats(0, 0, 0.001f);
    private final Consumer<QueryChunk> integrate = chunk -> chunk.addScaledFloats(0, 0, 0, 1, 0.05f);

    @Setup
    public void setup() {
        var selected = FloatKernels.select(kernel, JvmCapabilities.capture(), some(VectorFloatKernels.provider()))
                .unwrapOrElse(error -> { throw new IllegalStateException("Kernel unavailable: " + error); });
        var id = new NamespacedId("livingrealms", "motion");
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "position"), ArenaColumnType.FLOAT),
                new ComponentField(new NamespacedId("livingrealms", "velocity"), ArenaColumnType.FLOAT))));
        var catalog = builder.build(Revision.INITIAL);
        var signature = ArchetypeSignature.of(catalog, List.of(id));
        var empty = ArchetypeSignature.of(catalog, List.of());
        var layout = new ArchetypeLayout(signature);
        int bytes = Math.addExact(1 << 20, Math.multiplyExact(entities, 128));
        budget = new MemoryBudget(bytes);
        store = EcsStorage.open(budget, backend, bytes, entities, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        try {
            for (int first = 0; first < entities; first += chunkCapacity) {
                int count = Math.min(chunkCapacity, entities - first);
                int chunk = store.addChunk(layout, chunkCapacity).unwrapOrElse(error -> { throw new AssertionError(error); });
                for (int i = 0; i < count; i++) {
                    last = store.tryCreateLocal(chunk);
                    if (last == GenerationalSlots.NO_HANDLE) throw new IllegalStateException("Fixture exhausted");
                    store.setFloat(last, 0, 1, ((first + i) % 17) * 0.001f);
                }
            }
            query = store.prepareQuery(new QuerySpecification(signature, empty, empty), selected);
            if (query.count() != entities) throw new IllegalStateException("Fixture count mismatch");
        } catch (RuntimeException | Error failure) {
            store.close();
            store = null;
            throw failure;
        }
    }

    @Benchmark
    public float add() {
        query.forEachChunk(add);
        return store.getFloat(last, 0, 0);
    }

    @Benchmark
    public float integrate() {
        query.forEachChunk(integrate);
        return store.getFloat(last, 0, 0);
    }

    @TearDown
    public void close() {
        if (store != null) {
            try {
                if (query.count() != entities) throw new IllegalStateException("Fixture count changed");
            } finally {
                store.close();
            }
            if (budget.reservedBytes() != 0) throw new IllegalStateException("Benchmark leaked reservations");
        }
    }
}
