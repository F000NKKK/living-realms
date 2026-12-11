package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class OverlayPipelineBenchmark {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final int ZONE_COLOR = 0x55caff;

    @Param({"1", "5"})
    public int outlines;

    private ZoneOverlayFrame first;
    private ZoneOverlayFrame identical;
    private ZoneOverlayFrame changed;
    private ZoneOverlayFrame partial;
    private byte[] encoded;
    private ClientZoneOverlay unchangedCache;
    private ClientZoneOverlay changingCache;
    private ClientZoneOverlay partialCache;
    private boolean partialAlternate;
    private boolean alternate;
    private record NativeFixture(ZoneRenderGeometry.Box box) {}
    private RenderProjectionCache<NativeFixture> nativeCache;
    private ZoneRenderGeometry nativeFirst;
    private ZoneRenderGeometry nativePartial;
    private boolean nativeAlternate;

    @Setup
    public void setup() {
        first = frame(0);
        identical = frame(0);
        changed = frame(1);
        var partialOutlines = new ArrayList<>(first.overlay().outlines());
        partialOutlines.set(0, changed.overlay().outlines().getFirst());
        partial = new ZoneOverlayFrame(WORLD, new ZoneOverlay(partialOutlines));
        partialCache = new ClientZoneOverlay();
        partialCache.accept(first);
        partialAlternate = true;
        encoded = ZoneOverlayCodec.encode(first);
        unchangedCache = new ClientZoneOverlay();
        unchangedCache.accept(first);
        changingCache = new ClientZoneOverlay();
        changingCache.accept(first);
        alternate = true;
        if (!first.equals(ZoneOverlayCodec.decode(encoded))
                || !first.equals(identical) || first.equals(changed)) {
            throw new IllegalStateException("Invalid overlay pipeline fixture");
        }
        var geometry = unchangedCache.geometry();
        unchangedCache.accept(identical);
        if (unchangedCache.geometry() != geometry) {
            throw new IllegalStateException("Identical overlay did not retain geometry");
        }
        var previous = partialCache.geometry();
        var projected = partialFrame();
        if (!projected.equals(ZoneRenderGeometry.from(partial.overlay()))
                || projected.boxes().getFirst() == previous.boxes().getFirst()) {
            throw new IllegalStateException("Invalid partial projection");
        }
        for (int i = 1; i < outlines; i++) {
            if (projected.boxes().get(i) != previous.boxes().get(i)) {
                throw new IllegalStateException("Unchanged box was rebuilt");
            }
        }
        partialCache.accept(first);
        partialAlternate = true;
        nativeFirst = partialCache.geometry();
        partialCache.accept(partial);
        nativePartial = partialCache.geometry();
        nativeCache = new RenderProjectionCache<>(NativeFixture::new);
        nativeCache.prepare(nativeFirst);
        nativeAlternate = true;
        partialCache.accept(first);
    }

    private ZoneOverlayFrame frame(int offset) {
        var boxes = new ArrayList<ZoneOverlay.Outline>(outlines);
        for (int i = 0; i < outlines; i++) {
            var bounds = Cuboid.between(new BlockPoint(i + offset, 0, 0), new BlockPoint(i + offset + 2, 2, 2));
            boxes.add(new ZoneOverlay.Outline(bounds, i == 0 ? ZoneOverlay.SELECTION_COLOR : ZONE_COLOR));
        }
        return new ZoneOverlayFrame(WORLD, new ZoneOverlay(boxes));
    }

    @Benchmark
    public byte[] encode() {
        return ZoneOverlayCodec.encode(first);
    }

    @Benchmark
    public ZoneOverlayFrame decode() {
        return ZoneOverlayCodec.decode(encoded);
    }

    @Benchmark
    public ZoneRenderGeometry rebuildGeometry() {
        return ZoneRenderGeometry.from(first.overlay());
    }

    @Benchmark
    public ZoneRenderGeometry unchangedFrame() {
        unchangedCache.accept(alternate ? first : identical);
        alternate = !alternate;
        return unchangedCache.geometry();
    }

    @Benchmark
    public ZoneRenderGeometry changedFrame() {
        changingCache.accept(alternate ? changed : first);
        alternate = !alternate;
        return changingCache.geometry();
    }

    @Benchmark
    public ZoneRenderGeometry partialFrame() {
        partialCache.accept(partialAlternate ? partial : first);
        partialAlternate = !partialAlternate;
        return partialCache.geometry();
    }

    @Benchmark
    public List<NativeFixture> nativeProjectionPartial() {
        var result = nativeCache.prepare(nativeAlternate ? nativePartial : nativeFirst);
        nativeAlternate = !nativeAlternate;
        return result;
    }

    @Benchmark
    public void particleFallbackGeometry(Blackhole blackhole) {
        for (var outline : first.overlay().outlines()) {
            blackhole.consume(ZoneWireframe.points(outline.bounds()));
        }
    }
}
