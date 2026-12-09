package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

/** Measures broad-phase update and exact submission filtering, not GPU rendering. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class SurveyViewWindowBenchmark {

    private static final int WALK_LENGTH = 32;
    private static final int GRID_EDGE = 16;
    private SurveyViewWindow window;
    private BlockPoint[] walk;
    private int step;
    private SurveyViewWindow.Window fixed;

    @Setup
    public void setup() {
        window = new SurveyViewWindow();
        walk = new BlockPoint[WALK_LENGTH];
        for (int i = 0; i < walk.length; i++) {
            walk[i] = new BlockPoint(i, 0, 0);
        }
        fixed = window.update(new BlockPoint(0, 0, 0));
        step = 0;
    }

    @Benchmark
    public SurveyViewWindow.Window movingWindow() {
        var result = window.update(walk[step]);
        step = (step + 1) % walk.length;
        return result;
    }

    @Benchmark
    public Cuboid exactBoundsWithoutRetention() {
        var center = walk[step];
        step = (step + 1) % walk.length;
        int radius = SurveyViewWindow.RADIUS;
        return new Cuboid(new BlockPoint(center.x() - radius, center.y() - radius, center.z() - radius),
                new BlockPoint(center.x() + radius, center.y() + radius, center.z() + radius));
    }

    @Benchmark
    public void filterDense4096(Blackhole blackhole) {
        int count = 0;
        for (int x = 8; x < 8 + GRID_EDGE; x++) {
            for (int y = 0; y < GRID_EDGE; y++) {
                for (int z = 0; z < GRID_EDGE; z++) {
                    if (fixed.includes(x, y, z)) {
                        count++;
                    }
                }
            }
        }
        blackhole.consume(count);
    }
}
