package io.github.f000nkkk.livingrealms.foundation.benchmark;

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

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class SpatialQueryBenchmark {

    private static final NamespacedId WORLD = new NamespacedId("benchmark", "world");
    private static final NamespacedId TYPE = new NamespacedId("benchmark", "zone");
    private static final UUID OWNER = new UUID(0, 1);
    private static final int GRID_WIDTH = 100;
    private static final int SPACING = 32;

    public enum Area { LOCAL, WIDE }

    @Param({"100", "1000", "10000"})
    public int zones;

    @Param({"LOCAL", "WIDE"})
    public Area area;

    private SpatialZoneRegistry registry;
    private List<SpatialZone> reference;
    private Cuboid query;

    private static Cuboid box(int x, int z, int endX, int endZ) {
        return new Cuboid(new BlockPoint(x, 0, z), new BlockPoint(endX, 3, endZ));
    }

    @Setup
    public void setup() {
        var world = box(-32, -32, GRID_WIDTH * SPACING, GRID_WIDTH * SPACING);
        registry = new SpatialZoneRegistry(Map.of(WORLD, world), Map.of(TYPE, new ZoneType(TYPE, false)),
                zones, Long.MAX_VALUE);
        for (int i = 0; i < zones; i++) {
            int x = i % GRID_WIDTH * SPACING;
            int z = i / GRID_WIDTH * SPACING;
            registry.create(OWNER, new UUID(0, i), new ZoneDefinition(WORLD, TYPE, box(x, z, x + 7, z + 7)))
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
        }
        reference = registry.snapshot();
        query = area == Area.LOCAL ? box(-1, -1, 48, 48) : world;
        if (!indexed().equals(bruteForce()) || indexed().isEmpty()) {
            throw new IllegalStateException("Invalid spatial query fixture");
        }
    }

    @Benchmark
    public List<SpatialZone> indexed() {
        return registry.intersecting(WORLD, query);
    }

    @Benchmark
    public List<SpatialZone> bruteForce() {
        return reference.stream().filter(zone -> zone.definition().dimension().equals(WORLD))
                .filter(zone -> zone.definition().bounds().intersects(query)).toList();
    }
}
