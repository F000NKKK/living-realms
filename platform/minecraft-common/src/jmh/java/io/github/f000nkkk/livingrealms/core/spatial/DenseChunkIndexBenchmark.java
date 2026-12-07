package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/** Direct dense bucket churn, excluding registry validation and UUID creation. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class DenseChunkIndexBenchmark {
    private static final NamespacedId WORLD = new NamespacedId("benchmark", "world");
    private static final NamespacedId TYPE = new NamespacedId("benchmark", "zone");
    private static final UUID OWNER = new UUID(1, 0);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(31, 0, 31));
    private static final Cuboid MOVED = new Cuboid(new BlockPoint(32, 0, 32), new BlockPoint(63, 0, 63));

    @Param({"16", "256", "1024"})
    public int occupancy;

    private ChunkZoneIndex index;
    private SpatialZone[] originals;
    private SpatialZone[] relocated;
    private int cursor;

    @Setup
    public void setup() {
        index = new ChunkZoneIndex(occupancy);
        originals = new SpatialZone[occupancy];
        relocated = new SpatialZone[occupancy];
        for (int i = 0; i < occupancy; i++) {
            var id = new UUID(0, i);
            originals[i] = zone(id, BOUNDS);
            relocated[i] = zone(id, MOVED);
            index.add(originals[i]);
        }
    }

    private static SpatialZone zone(UUID id, Cuboid bounds) {
        return new SpatialZone(id, OWNER, new ZoneDefinition(WORLD, TYPE, bounds),
                Revision.INITIAL, Revision.INITIAL, Revision.INITIAL);
    }

    @TearDown
    public void close() {
        index.close();
    }

    @Benchmark
    public void moveAndReturn() {
        // Rotate through the oldest memberships rather than repeatedly moving the head.
        var first = originals[cursor];
        var moved = relocated[cursor];
        index.update(first, moved);
        index.update(moved, first);
        cursor = (cursor + 1) % occupancy;
    }
}
