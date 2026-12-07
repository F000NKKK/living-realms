package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;

/** Immutable render boxes, inclusive block coordinates converted to outer faces in double precision. */
public record ZoneRenderGeometry(List<Box> boxes) {

    private static final int STROKE_ALPHA = 0xff000000;
    private static final int FILL_ALPHA = 0x24000000;
    private static final float STROKE_WIDTH = 2.0f;
    private static final int SELECTION_FILL_ALPHA = 0x18000000;
    private static final float SELECTION_STROKE_WIDTH = 3.0f;
    private static final int TARGET_FILL_ALPHA = 0x10000000;
    private static final float TARGET_STROKE_WIDTH = 4.0f;

    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            int strokeArgb, int fillArgb, float strokeWidth) {}

    public ZoneRenderGeometry {
        boxes = List.copyOf(boxes);
    }

    public static ZoneRenderGeometry from(ZoneOverlay overlay) {
        return project(overlay, List.of(), List.of());
    }

    /** Same-dimension update only; both previous lists belong to the same immutable frame. */
    static ZoneRenderGeometry reconcile(ZoneOverlay overlay, ZoneOverlay previous, ZoneRenderGeometry geometry) {
        return project(overlay, previous.outlines(), geometry.boxes());
    }

    private static ZoneRenderGeometry project(ZoneOverlay overlay, List<ZoneOverlay.Outline> previous,
            List<Box> previousBoxes) {
        var outlines = overlay.outlines();
        var boxes = new Box[outlines.size()];
        for (int i = 0; i < boxes.length; i++) {
            var outline = outlines.get(i);
            boxes[i] = reuseOrCreate(outline, previous, previousBoxes);
        }
        return new ZoneRenderGeometry(List.of(boxes));
    }

    /** The wire frame has at most five outlines; a bounded linear lookup needs no temporary map. */
    private static Box reuseOrCreate(ZoneOverlay.Outline outline, List<ZoneOverlay.Outline> previous,
            List<Box> previousBoxes) {
        for (int i = 0; i < previous.size(); i++) {
            if (outline.equals(previous.get(i))) {
                return previousBoxes.get(i);
            }
        }
        return createBox(outline);
    }

    private static Box createBox(ZoneOverlay.Outline outline) {
        var min = outline.bounds().min();
        var max = outline.bounds().max();
        boolean selection = outline.rgb() == ZoneOverlay.SELECTION_COLOR;
        boolean target = outline.rgb() == ZoneOverlay.TARGET_COLOR;
        int fillAlpha = target ? TARGET_FILL_ALPHA : selection ? SELECTION_FILL_ALPHA : FILL_ALPHA;
        float strokeWidth = target ? TARGET_STROKE_WIDTH : selection ? SELECTION_STROKE_WIDTH : STROKE_WIDTH;
        return new Box(min.x(), min.y(), min.z(), (double) max.x() + 1,
                (double) max.y() + 1, (double) max.z() + 1,
                STROKE_ALPHA | outline.rgb(), fillAlpha | outline.rgb(), strokeWidth);
    }
}
