package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;

/** Immutable render boxes, inclusive block coordinates converted to outer faces in double precision. */
public record ZoneRenderGeometry(List<Box> boxes) {

    private static final int STROKE_ALPHA = 0xff000000;
    private static final int FILL_ALPHA = 0x24000000;
    private static final float STROKE_WIDTH = 2.0f;

    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            int strokeArgb, int fillArgb, float strokeWidth) {}

    public ZoneRenderGeometry {
        boxes = List.copyOf(boxes);
    }

    public static ZoneRenderGeometry from(ZoneOverlay overlay) {
        return new ZoneRenderGeometry(overlay.outlines().stream().map(outline -> {
            var min = outline.bounds().min();
            var max = outline.bounds().max();
            return new Box(min.x(), min.y(), min.z(), (double) max.x() + 1,
                    (double) max.y() + 1, (double) max.z() + 1,
                    STROKE_ALPHA | outline.rgb(), FILL_ALPHA | outline.rgb(), STROKE_WIDTH);
        }).toList());
    }
}
