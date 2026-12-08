package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.ArrayList;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.GuideScale;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Three signed world axes around the active logical corner, independent of camera or loader APIs. */
public final class WandAxisGuides {
    private static final int[] COLORS = {0xffff7b7b, 0xff70e0a1, 0xff79aaff};
    private enum Style {
        IDLE(0.035, 1.0f, 0x50000000, SpatialAxisManipulator.IDLE_LENGTH),
        ACTIVE(0.075, 2.5f, 0x50000000, SpatialAxisManipulator.ACTIVE_LENGTH),
        HOVER(0.065, 2.0f, 0x90000000, SpatialAxisManipulator.IDLE_LENGTH),
        ACTIVE_HOVER(0.095, 3.0f, 0x90000000, SpatialAxisManipulator.ACTIVE_LENGTH),
        CAPTURED(0.115, 3.5f, 0xb0000000, SpatialAxisManipulator.ACTIVE_LENGTH);

        final double radius;
        final float stroke;
        final int fill;
        final double length;

        Style(double radius, float stroke, int fill, double length) {
            this.radius = radius;
            this.stroke = stroke;
            this.fill = fill;
            this.length = length;
        }

        static Style resolve(boolean active, boolean hovered, boolean captured) {
            if (active) {
                if (captured) {
                    return CAPTURED;
                }
                return hovered ? ACTIVE_HOVER : ACTIVE;
            }
            return hovered ? HOVER : IDLE;
        }
    }
    private ZoneRenderGeometry source = WandCoordinatePreview.EMPTY;
    private ZoneRenderGeometry frame = WandCoordinatePreview.EMPTY;
    private BlockPoint previousPoint;
    private GuideScale previousScale = GuideScale.NEAR;
    private final Style[] styles = new Style[WandCoordinateEditor.AXES];
    private final ZoneRenderGeometry.Box[] guides = new ZoneRenderGeometry.Box[WandCoordinateEditor.AXES];

    public ZoneRenderGeometry update(ZoneRenderGeometry markers, Option<WandUiAction.Coordinates> points, int field) {
        return update(markers, points, field, none(), false);
    }

    /** Hover changes only appearance; it must never change the pickable guide length. */
    public ZoneRenderGeometry update(ZoneRenderGeometry markers, Option<WandUiAction.Coordinates> points,
            int field, Option<Axis> hover, boolean captured) {
        return update(markers, points, field, hover, captured, GuideScale.NEAR);
    }

    public ZoneRenderGeometry update(ZoneRenderGeometry markers, Option<WandUiAction.Coordinates> points,
            int field, Option<Axis> hover, boolean captured, GuideScale scale) {
        if (markers.boxes().isEmpty() || !(points instanceof Some<WandUiAction.Coordinates>(var corners))) {
            clear();
            return WandCoordinatePreview.EMPTY;
        }
        var point = field < WandCoordinateEditor.AXES ? corners.first() : corners.second();
        int axis = field % WandCoordinateEditor.AXES;
        boolean samePoint = point.equals(previousPoint) && previousScale == scale;
        int hovered = hover instanceof Some<Axis>(var hoveredAxis) ? hoveredAxis.ordinal() : -1;
        boolean unchanged = source == markers && samePoint;
        for (int i = 0; i < guides.length; i++) {
            var style = Style.resolve(i == axis, hovered == i, captured);
            if (!samePoint || styles[i] != style) {
                guides[i] = guide(point, i, style, scale);
                styles[i] = style;
                unchanged = false;
            }
        }
        if (unchanged) {
            return frame;
        }
        var boxes = new ArrayList<ZoneRenderGeometry.Box>(markers.boxes().size() + guides.length);
        boxes.addAll(markers.boxes());
        for (var box : guides) {
            boxes.add(box);
        }
        frame = new ZoneRenderGeometry(boxes);
        source = markers;
        previousPoint = point;
        previousScale = scale;
        return frame;
    }

    private static ZoneRenderGeometry.Box guide(BlockPoint point, int axis, Style style, GuideScale scale) {
        double radius = style.radius * scale.factor();
        double length = style.length * scale.factor();
        double x = point.x() + 0.5;
        double y = point.y() + 0.5;
        double z = point.z() + 0.5;
        double dx = axis == 0 ? length : radius;
        double dy = axis == 1 ? length : radius;
        double dz = axis == 2 ? length : radius;
        int color = COLORS[axis];
        return new ZoneRenderGeometry.Box(x - dx, y - dy, z - dz, x + dx, y + dy, z + dz,
                color, style.fill | (color & 0x00ffffff), style.stroke);
    }

    public void clear() {
        source = WandCoordinatePreview.EMPTY;
        frame = WandCoordinatePreview.EMPTY;
        previousPoint = null;
        java.util.Arrays.fill(guides, null);
        java.util.Arrays.fill(styles, null);
    }
}
