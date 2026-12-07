package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayout;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayoutCache;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiRequestCodec;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

/** Baselines for the common UI hot paths; jmhSmoke includes GC allocation profiling. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class UiPipelineBenchmark {

    private static final int WIDTH = 1000;
    private static final int HEIGHT = 520;
    private static final int LINE_HEIGHT = 12;
    private static final int SETTINGS_ROWS = 3;
    private static final int CONTEXT_ROWS = 5;
    private static final int HINT_ROWS = 8;
    private static final int RIGHT_INSET = 0;
    private final UiPeripheralHudLayoutCache cache = new UiPeripheralHudLayoutCache();
    private final byte[] request = WandUiRequestCodec.encode(new UiRequest<WandUiAction>(
            new UUID(1, 2), new WandUiAction.Type(new NamespacedId("livingrealms", "roadway"), false)));
    private final byte[] malformed = new byte[1];

    @Benchmark
    public Object validRequest() {
        return WandUiRequestCodec.decodeResult(request);
    }

    @Benchmark
    public Object invalidRequest() {
        return WandUiRequestCodec.decodeResult(malformed);
    }

    @Benchmark
    public Object cachedLayout() {
        return cache.resolve(WIDTH, HEIGHT, LINE_HEIGHT, SETTINGS_ROWS, CONTEXT_ROWS, HINT_ROWS, RIGHT_INSET);
    }

    @Benchmark
    public Object uncachedLayout() {
        return UiPeripheralHudLayout.calculate(WIDTH, HEIGHT, LINE_HEIGHT, SETTINGS_ROWS, CONTEXT_ROWS, HINT_ROWS, RIGHT_INSET);
    }
}
