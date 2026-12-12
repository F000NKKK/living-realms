package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenIdentityIndex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPartitionPool;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.openjdk.jmh.annotations.*;

/** Same resident rows and deterministic mixed lookups in both routing modes. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class CitizenRouteBenchmark {
    private static final int PER_PARTITION = 250;
    private static final int QUERY_COUNT = 4096;
    private static final UUID HOME = new UUID(1, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"10000", "100000"})
    public int residents;

    @Param({"SCAN", "INDEXED"})
    public String routing;

    private MemoryBudget budget;
    private MemoryScope scope;
    private SettlementRegistry settlements;
    private CitizenPartitionPool pool;
    private UUID[] queries;
    private int cursor;
    private int partitions;

    private static UUID citizen(int ordinal) {
        return new UUID(42, ordinal);
    }

    @Setup
    public void setup() {
        partitions = residents / PER_PARTITION;
        budget = new MemoryBudget(64L << 20);
        scope = new MemoryScope(budget, backend);
        settlements = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                1, budget).ok().toOptional().orElseThrow();
        settlements.found(HOME, citizen(0), WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
        var registry = PartitionRegistry.allocate(scope.allocateArena(partitions * 64).ok().toOptional().orElseThrow(),
                partitions).ok().toOptional().orElseThrow();
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(CitizenPopulation.SCHEMA).ok().toOptional().orElseThrow();
        var catalog = builder.build(Revision.INITIAL);
        var config = new CitizenPartitionPool.Configuration(256, 512, 32768, 65536);
        if (routing.equals("INDEXED")) {
            int slots = Integer.highestOneBit(residents - 1) * 4;
            var routes = CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(slots))
                    .ok().toOptional().orElseThrow(), slots).ok().toOptional().orElseThrow();
            pool = new CitizenPartitionPool(registry, budget, backend, catalog, config, routes);
        } else {
            pool = new CitizenPartitionPool(registry, budget, backend, catalog, config);
        }
        for (int part = 0; part < partitions; part++) {
            var partition = pool.provision().ok().toOptional().orElseThrow();
            for (int row = 0; row < PER_PARTITION; row++) {
                pool.admitTo(partition, settlements, citizen(part * PER_PARTITION + row), HOME)
                        .ok().toOptional().orElseThrow();
            }
        }
        queries = new UUID[QUERY_COUNT];
        var random = new Random(0xB17A51L);
        for (int i = 0; i < queries.length; i++) {
            int id = random.nextInt(residents);
            queries[i] = (i & 1) == 0 ? citizen(id) : new UUID(43, id);
            if (pool.referenceFor(queries[i]).isSome() != ((i & 1) == 0)) {
                throw new IllegalStateException("Invalid route benchmark fixture");
            }
        }
        cursor = 0;
    }

    /** 50% existing IDs, 50% absent IDs, no allocation of query UUIDs in measured code. */
    @Benchmark
    public Option<EntityRef> mixedLookup() {
        var query = queries[cursor];
        cursor = (cursor + 1) & (QUERY_COUNT - 1);
        return pool.referenceFor(query);
    }

    @TearDown
    public void close() {
        for (int i = 0; i < residents; i++) {
            var id = citizen(i);
            if (!pool.remove(id, pool.referenceFor(id).toOptional().orElseThrow())) {
                throw new IllegalStateException("Route benchmark failed to remove resident");
            }
        }
        if (pool.reclaimEmpty(partitions) != partitions) throw new IllegalStateException("Route benchmark leaked stores");
        settlements.close();
        scope.close();
        if (budget.reservedBytes() != 0) throw new IllegalStateException("Route benchmark leaked memory");
    }
}
