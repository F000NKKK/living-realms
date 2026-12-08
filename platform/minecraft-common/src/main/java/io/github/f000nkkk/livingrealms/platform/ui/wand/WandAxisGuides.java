package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.ArrayList;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator;

/** Three signed world axes around the active logical corner, independent of camera or loader APIs. */
public final class WandAxisGuides {
    private static final int[] COLORS = {0xffff7b7b, 0xff70e0a1, 0xff79aaff};
     private static final double IDLE_RADIUS = 0.035;
    private static final double ACTIVE_RADIUS = 0.075;
    private static final int FILL_ALPHA = 0x50000000;
    private ZoneRenderGeometry source = WandCoordinatePreview.EMPTY;
    private ZoneRenderGeometry frame = WandCoordinatePreview.EMPTY;
    private BlockPoint previousPoint;
    private int previousAxis;
    private final ZoneRenderGeometry.Box[] guides = new ZoneRenderGeometry.Box[WandCoordinateEditor.AXES];

    public ZoneRenderGeometry update(ZoneRenderGeometry markers, Option<WandUiAction.Coordinates> points, int field) {
        if (markers.boxes().isEmpty() || !(points instanceof Some<WandUiAction.Coordinates>(var corners))) {
            clear();
            return WandCoordinatePreview.EMPTY;
        }
        var point = field < WandCoordinateEditor.AXES ? corners.first() : corners.second();
        int axis = field % WandCoordinateEditor.AXES;
        boolean samePoint = point.equals(previousPoint);
        if (source == markers && samePoint && previousAxis == axis) {
            return frame;
        }
        for (int i = 0; i < guides.length; i++) {
            if (!samePoint || (i == previousAxis) != (i == axis)) {
                guides[i] = guide(point, i, i == axis);
            }
        }
        var boxes = new ArrayList<ZoneRenderGeometry.Box>(markers.boxes().size() + guides.length);
        boxes.addAll(markers.boxes());
        for (var box : guides) {
            boxes.add(box);
        }
        frame = new ZoneRenderGeometry(boxes);
        source = markers;
        previousPoint = point;
        previousAxis = axis;
        return frame;
    }

    private static ZoneRenderGeometry.Box guide(BlockPoint point, int axis, boolean active) {
        double radius = active ? ACTIVE_RADIUS : IDLE_RADIUS;
        double length = active ? SpatialAxisManipulator.ACTIVE_LENGTH : SpatialAxisManipulator.IDLE_LENGTH;
        double x = point.x() + 0.5;
        double y = point.y() + 0.5;
        double z = point.z() + 0.5;
        double dx = axis == 0 ? length : radius;
        double dy = axis == 1 ? length : radius;
        double dz = axis == 2 ? length : radius;
        int color = COLORS[axis];
        return new ZoneRenderGeometry.Box(x - dx, y - dy, z - dz, x + dx, y + dy, z + dz,
                color, FILL_ALPHA | (color & 0x00ffffff), active ? 2.5f : 1.0f);
    }

    public void clear() {
        source = WandCoordinatePreview.EMPTY;
        frame = WandCoordinatePreview.EMPTY;
        previousPoint = null;
        java.util.Arrays.fill(guides, null);
    }
}
