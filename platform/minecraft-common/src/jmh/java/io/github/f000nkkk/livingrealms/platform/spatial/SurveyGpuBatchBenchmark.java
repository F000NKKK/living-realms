package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/** CPU staging benchmark; no driver, upload or GPU draw is measured. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class SurveyGpuBatchBenchmark {

    private static final int COUNT = SurveyRenderInstances.BATCH_LIMIT;
    private static final int WORDS = SurveyRenderInstances.INTS_PER_INSTANCE;
    private static final BlockPoint ORIGIN = new BlockPoint(0,0,0);
    private static final SurveyGpuBatchEncoder.Visibility ALL = (x,y,z)->true;
    private static final SurveyGpuBatchEncoder.Visibility HALF = (x,y,z)->(x&1)==0;
    private int[] source;
    private ByteBuffer target;

    @Setup
    public void setup() {
        source = new int[COUNT*WORDS];
        for(int i=0;i<COUNT;i++) {
            source[i*WORDS]=i;
            source[i*WORDS+3]=SurveyRenderInstances.PLACEMENT_ARGB;
        }
        target=ByteBuffer.allocateDirect(SurveyGpuBatchEncoder.MAX_BATCH_BYTES).order(ByteOrder.nativeOrder());
        if (packAll()!=COUNT*SurveyGpuBatchEncoder.STRIDE_BYTES || packHalf()!=COUNT/2*SurveyGpuBatchEncoder.STRIDE_BYTES) {
            throw new IllegalStateException("Invalid GPU batch fixture");
        }
    }

    @Benchmark
    public int packAll() {
        return pack(ALL);
    }

    @Benchmark
    public int packHalf() {
        return pack(HALF);
    }

    private int pack(SurveyGpuBatchEncoder.Visibility visibility) {
        target.clear();
        SurveyGpuBatchEncoder.encode(source,COUNT,ORIGIN,visibility,target).ok().toOptional().orElseThrow();
        return target.position();
    }
}
