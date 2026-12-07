package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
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
import org.openjdk.jmh.annotations.TearDown;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class OverlayCaptureBenchmark {

    private static final NamespacedId WORLD = new NamespacedId("benchmark", "world");
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "roadway");
    private static final NamespacedId HIDDEN = new NamespacedId("livingrealms", "residential");
    private static final UUID OWNER = new UUID(1, 0);
    private static final UUID OTHER = new UUID(2, 0);
    private static final int RADIUS = 16;
    private static final int GRID_WIDTH = 2 * RADIUS + 1;
    private static final Cuboid INTEREST = new Cuboid(new BlockPoint(-RADIUS, -RADIUS, -RADIUS),
            new BlockPoint(RADIUS, RADIUS, RADIUS));
    private static final Cuboid SELECTION = Cuboid.between(new BlockPoint(-1, 0, -1), new BlockPoint(1, 1, 1));
    private static final Predicate<SpatialZone> VISIBLE = zone -> zone.definition().type().equals(ROAD);

    @Param({"4", "64", "256", "1024"})
    public int ownedCandidates;

    private PlayerZoneAccess access;
    private SpatialZoneRegistry registry;

    @Setup
    public void setup() {
        registry = new SpatialZoneRegistry(Map.of(WORLD, INTEREST),
                Map.of(ROAD, new ZoneType(ROAD, false), HIDDEN, new ZoneType(HIDDEN, false)),
                ownedCandidates * 3, INTEREST.volume());
        access = new PlayerZoneAccess(registry, OWNER, WORLD);
        var other = new PlayerZoneAccess(registry, OTHER, WORLD);
        for (int i = 0; i < ownedCandidates; i++) {
            var point = new BlockPoint(i % GRID_WIDTH - RADIUS, 0, i / GRID_WIDTH - RADIUS);
            var bounds = Cuboid.between(point, point);
            access.create(new UUID(0, i), ROAD, bounds).unwrapOrElse(error -> { throw new AssertionError(error); });
            access.create(new UUID(1, i), HIDDEN, bounds).unwrapOrElse(error -> { throw new AssertionError(error); });
            other.create(new UUID(2, i), ROAD, bounds).unwrapOrElse(error -> { throw new AssertionError(error); });
        }
        var result = capture();
        if (result.outlines().size() != ZoneOverlay.MAX_ZONES + 1
                || result.outlines().getFirst().rgb() != ZoneOverlay.SELECTION_COLOR
                || result.outlines().subList(1, result.outlines().size()).stream().anyMatch(outline -> outline.rgb() != 0x55caff)) {
            throw new IllegalStateException("Invalid overlay capture fixture");
        }
    }

    @TearDown
    public void tearDown() {
        registry.close();
    }

    @Benchmark
    public ZoneOverlay capture() {
        return ZoneOverlay.capture(access, some(SELECTION), INTEREST, VISIBLE);
    }
}
