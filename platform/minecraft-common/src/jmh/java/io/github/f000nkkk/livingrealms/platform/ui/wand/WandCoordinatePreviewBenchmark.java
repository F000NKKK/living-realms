package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import io.github.f000nkkk.livingrealms.platform.spatial.RenderProjectionCache;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialViewportRay;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class WandCoordinatePreviewBenchmark {
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 319;
    private static final String PASTE = "-120 64 200; -100 80 220";
    private static final SpatialAxisManipulator.Ray WORLD_START = worldRay(-118.5);
    private static final SpatialAxisManipulator.Ray WORLD_MOVE = worldRay(-117.5);
    private static SpatialAxisManipulator.Ray worldRay(double x) {
        return new SpatialAxisManipulator.Ray(new SpatialAxisManipulator.Vector(x, 64.5, 210),
                new SpatialAxisManipulator.Vector(0, 0, -1));
    }

    private static final SpatialViewportRay.Frame VIEW = new SpatialViewportRay.Frame(
            WORLD_START.origin(), new SpatialViewportRay.ClipRow(2, 0, 0, 0),
            new SpatialViewportRay.ClipRow(0, 1, 0, 0),
            new SpatialViewportRay.ClipRow(0, 0, 0, -1),
            new SpatialViewportRay.ClipRow(0, 0, 1, 0.5));

    private WandCoordinateEditor editor;
    private WandCoordinatePreview preview;
    private WandCornerMarkers markers;
    private WandAxisGuides guides;
    private RenderProjectionCache<ProjectedBox> nativeProjection;
    private record ProjectedBox(ZoneRenderGeometry.Box source) {}
    private WandAxisHover hover;
    private WandPanelPlacement placement;
    private io.github.f000nkkk.livingrealms.foundation.types.Option<WandPanelLayout.Panel> panel;
    private static final io.github.f000nkkk.livingrealms.foundation.types.Option<SpatialAxisManipulator.Ray> HOVER_RAY = some(WORLD_START);
    private int direction;
    private static final BlockPoint SCALE_ANCHOR = new BlockPoint(-120, 64, 200);
    private static final SpatialAxisManipulator.Vector SCALE_EYE =
            new SpatialAxisManipulator.Vector(-119.5, 64.5, 232.5);

    @Setup
    public void setup() {
        editor = new WandCoordinateEditor(some(new BlockPoint(-120, 64, 200)),
                some(new BlockPoint(-100, 80, 220)));
        preview = new WandCoordinatePreview();
        markers = new WandCornerMarkers();
        guides = new WandAxisGuides();
        nativeProjection = new RenderProjectionCache<>(ProjectedBox::new);
        hover = new WandAxisHover();
        placement = new WandPanelPlacement();
        panel = new WandPanelLayout().resolve(new WandPanelLayout.Input(800, 400, 9, 100, 75, 0, 0,
                WandPanelLayout.Mode.FORM, io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes.DEFAULT.metrics()));
        panel.inspect(value -> {
            placement.begin(value, value.contentX(), value.contentY());
            placement.move(value.contentX() + 100, value.contentY() + 20, 800, 400);
            placement.end(true);
        });
        direction = 1;
        if (cachedPreview().boxes().size() != 1) {
            throw new AssertionError("Invalid benchmark preview fixture");
        }
    }

    @Benchmark
    public ZoneRenderGeometry cachedPreview() {
        return preview.update(editor.bounds(), MIN_Y, MAX_Y);
    }

    @Benchmark
    public Object singleCoordinateProjection() {
        editor.nudge(direction, false);
        direction = -direction;
        return editor.action();
    }

    @Benchmark
    public Object equivalentCoordinateTextProjection() {
        editor.paste(direction > 0 ? "-0120" : "-120");
        direction = -direction;
        return editor.action();
    }

    @Benchmark
    public ZoneRenderGeometry translatePreview() {
        editor.nudge(direction, true);
        direction = -direction;
        return cachedPreview();
    }

    @Benchmark
    public ZoneRenderGeometry vectorTranslationPreview() {
        editor.translate(direction, direction, -direction);
        direction = -direction;
        return cachedPreview();
    }

    @Benchmark
    public ZoneRenderGeometry relativeClipboardPreview() {
        editor.paste(direction > 0 ? "~1 ~1 ~-1 ~1 ~1 ~-1" : "~-1 ~-1 ~1 ~-1 ~-1 ~1");
        direction = -direction;
        return cachedPreview();
    }

    @Benchmark
    public ZoneRenderGeometry resizePreview() {
        editor.resize(direction);
        direction = -direction;
        return cachedPreview();
    }

    @Benchmark
    public ZoneRenderGeometry exactSizePreview() {
        editor.resizeTo(direction > 0 ? 21 : 22, 16, 21);
        direction = -direction;
        return cachedPreview();
    }

    @Benchmark
    public ZoneRenderGeometry undoRedoPreview() {
        editor.nudge(1, true);
        editor.undo();
        editor.redo();
        editor.undo();
        return cachedPreview();
    }

    @Benchmark
    public ZoneRenderGeometry cachedAxisGuides() {
        return guides.update(markers.update(cachedPreview(), editor.action(), editor.focus()),
                editor.action(), editor.focus());
    }

    @Benchmark
    public Object partialNativeProjection() {
        editor.focus(WandCoordinateEditor.AXES);
        editor.nudge(direction, false);
        direction = -direction;
        return nativeProjection.prepare(cachedAxisGuides());
    }

    @Benchmark
    public Object cachedNativeProjection() {
        return nativeProjection.prepare(cachedAxisGuides());
    }

    @Benchmark
    public Object cachedPanelPlacement() {
        return placement.resolve(panel, 800, 400);
    }

    @Benchmark
    public ZoneRenderGeometry distantCachedHoveredAxis() {
        var scale = SpatialAxisManipulator.GuideScale.FAR;
        var hovered = hover.update(editor.action(), editor.focus(), HOVER_RAY, scale);
        return guides.update(markers.update(cachedPreview(), editor.action(), editor.focus()),
                editor.action(), editor.focus(), hovered, false, scale);
    }

    @Benchmark
    public ZoneRenderGeometry cachedHoveredAxis() {
        var hovered = hover.update(editor.action(), editor.focus(), HOVER_RAY);
        return guides.update(markers.update(cachedPreview(), editor.action(), editor.focus()),
                editor.action(), editor.focus(), hovered, false);
    }

    @Benchmark
    public ZoneRenderGeometry axisDragPreview() {
        editor.beginAxisDrag(0, WandCoordinateStep.ONE, false, true);
        editor.dragAxis(6);
        editor.dragAxis(7);
        var frame = cachedAxisGuides();
        editor.endAxisDrag(false);
        return frame;
    }

    @Benchmark
    public Object stableGuideScale() {
        return SpatialAxisManipulator.GuideScale.forEye(SCALE_EYE, SCALE_ANCHOR,
                SpatialAxisManipulator.GuideScale.MEDIUM);
    }

    @Benchmark
    public Object directAxisPick() {
        return SpatialAxisManipulator.pick(WORLD_START, SCALE_ANCHOR,
                SpatialAxisManipulator.Axis.X, SpatialAxisManipulator.GuideScale.NEAR);
    }

    @Benchmark
    public Object viewportRay() {
        return SpatialViewportRay.ray(VIEW, 650, 310, 1280, 720);
    }

    @Benchmark
    public ZoneRenderGeometry worldAxisDragPreview() {
        editor.beginWorldDrag(WORLD_START, WandCoordinateStep.ONE, false, true);
        editor.dragWorld(WORLD_MOVE);
        var frame = cachedAxisGuides();
        editor.endAxisDrag(false);
        return frame;
    }

    @Benchmark
    public ZoneRenderGeometry pastePreview() {
        editor.paste(PASTE);
        return cachedPreview();
    }
}
