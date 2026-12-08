package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.ArrayList;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;

/** Form-local world handles. Logical identity is independent of normalized bounds. */
public final class WandCornerMarkers {
    public static final int FIRST_COLOR = 0xff67e8f9;
    public static final int SECOND_COLOR = 0xfff0abfc;
    private static final int FILL_ALPHA = 0x30000000;
    private static final double ACTIVE_RADIUS = 0.40;
    private static final double IDLE_RADIUS = 0.24;
    private static final float ACTIVE_STROKE = 4.0f;
    private static final float IDLE_STROKE = 2.0f;
    private ZoneRenderGeometry source = WandCoordinatePreview.EMPTY;
    private ZoneRenderGeometry cached = WandCoordinatePreview.EMPTY;
    private boolean previousFirst;
    private BlockPoint firstPoint;
    private BlockPoint secondPoint;
    private ZoneRenderGeometry.Box firstBox;
    private ZoneRenderGeometry.Box secondBox;

    /** Focus changes only the handles; reuse the native projection of the unchanged region. */
    public ZoneRenderGeometry update(ZoneRenderGeometry region, Option<WandUiAction.Coordinates> points,
            int focusedField) {
        if (region.boxes().isEmpty() || !(points instanceof Some<WandUiAction.Coordinates>(var corners))) {
            clear();
            return WandCoordinatePreview.EMPTY;
        }
        boolean first = focusedField < WandCoordinateEditor.AXES;
        boolean sameFocus = previousFirst == first;
        boolean sameFirst = sameFocus && corners.first().equals(firstPoint);
        boolean sameSecond = sameFocus && corners.second().equals(secondPoint);
        if (sameFirst && sameSecond && source == region) {
            return cached;
        }
        if (!sameFirst) {
            firstBox = box(corners.first(), first, FIRST_COLOR);
            firstPoint = corners.first();
        }
        if (!sameSecond) {
            secondBox = box(corners.second(), !first, SECOND_COLOR);
            secondPoint = corners.second();
        }
        var boxes = new ArrayList<ZoneRenderGeometry.Box>(region.boxes().size() + 2);
        boxes.addAll(region.boxes());
        boxes.add(firstBox);
        boxes.add(secondBox);
        cached = new ZoneRenderGeometry(boxes);
        source = region;
        previousFirst = first;
        return cached;
    }

    private static ZoneRenderGeometry.Box box(BlockPoint p, boolean active, int color) {
        double radius = active ? ACTIVE_RADIUS : IDLE_RADIUS;
        double x = p.x() + 0.5;
        double y = p.y() + 0.5;
        double z = p.z() + 0.5;
        return new ZoneRenderGeometry.Box(x - radius, y - radius, z - radius,
                x + radius, y + radius, z + radius, color,
                FILL_ALPHA | (color & 0x00ffffff), active ? ACTIVE_STROKE : IDLE_STROKE);
    }

    public void clear() {
        source = WandCoordinatePreview.EMPTY;
        cached = WandCoordinatePreview.EMPTY;
        firstPoint = null;
        secondPoint = null;
        firstBox = null;
        secondBox = null;
    }
}
