package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/** Indexed queries with sparse and overlapping buckets, and the bounded scan fallback. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class SpatialIndexBenchmark {
    private static final NamespacedId WORLD = new NamespacedId("benchmark", "world");
    private static final NamespacedId TYPE = new NamespacedId("benchmark", "zone");
    private static final UUID OWNER = new UUID(1, 0);
    private static final int GRID = 32;
    private static final int CELL = 16;
    private static final int WORLD_SIZE = GRID * CELL;
    private static final Cuboid WORLD_BOUNDS = box(0, 0, WORLD_SIZE - 1, WORLD_SIZE - 1);
    private static final Cuboid LOCAL = box(0, 0, 2 * CELL - 1, 2 * CELL - 1);
    private static final Cuboid EMPTY = box(-CELL, -CELL, -1, -1);

    @Param({"256", "1024"})
    public int zones;

    private SpatialZoneRegistry registry;

    @Setup
    public void setup() {
        registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS),
                Map.of(TYPE, new ZoneType(TYPE, false)), zones, WORLD_BOUNDS.volume());
        for (int i = 0; i < zones; i++) {
            int x = (i % GRID) * CELL;
            int z = (i / GRID) * CELL;
            registry.create(OWNER, new UUID(0, i), new ZoneDefinition(WORLD, TYPE, box(x, z,
                    Math.min(x + CELL, WORLD_SIZE - 1), Math.min(z + CELL, WORLD_SIZE - 1))))
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
        }
        if (registry.intersecting(WORLD, WORLD_BOUNDS).size() != zones
                || registry.intersecting(WORLD, LOCAL).size() != 4
                || !registry.intersecting(WORLD, EMPTY).isEmpty()) {
            throw new IllegalStateException("Invalid spatial benchmark fixture");
        }
    }

    private static Cuboid box(int x, int z, int endX, int endZ) {
        return new Cuboid(new BlockPoint(x, 0, z), new BlockPoint(endX, 0, endZ));
    }

    @Benchmark
    public List<SpatialZone> localQuery() {
        return registry.intersecting(WORLD, LOCAL);
    }

    @Benchmark
    public List<SpatialZone> emptyQuery() {
        return registry.intersecting(WORLD, EMPTY);
    }

    @Benchmark
    public List<SpatialZone> broadQuery() {
        return registry.intersecting(WORLD, WORLD_BOUNDS);
    }
}
