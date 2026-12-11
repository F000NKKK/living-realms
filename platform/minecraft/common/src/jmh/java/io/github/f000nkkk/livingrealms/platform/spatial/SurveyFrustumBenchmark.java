package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/** CPU-only camera-plane rejection for 4096 unit blocks. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class SurveyFrustumBenchmark {

    private static final int EDGE = 16;
    private static final int HALF = EDGE / 2;
    private SurveyFrustum frustum;

    @Setup
    public void setup() {
        frustum = SurveyFrustum.create(0, 0, 0, List.of(
                new SurveyFrustum.Plane(1,0,1,0), new SurveyFrustum.Plane(-1,0,1,0),
                new SurveyFrustum.Plane(0,2,1,0), new SurveyFrustum.Plane(0,-2,1,0),
                new SurveyFrustum.Plane(0,0,1,-1), new SurveyFrustum.Plane(0,0,-1,24)))
                .ok().toOptional().orElseThrow();
        int visible = dense4096();
        if (visible <= 0 || visible >= EDGE * EDGE * EDGE) {
            throw new IllegalStateException("Frustum benchmark must include visible and rejected blocks");
        }
    }

    @Benchmark
    public int dense4096() {
        int visible = 0;
        for (int x = -HALF; x < HALF; x++) {
            for (int y = -HALF; y < HALF; y++) {
                for (int z = -HALF; z < HALF; z++) {
                    if (frustum.includesBlock(x, y, z)) {
                        visible++;
                    }
                }
            }
        }
        return visible;
    }
}
