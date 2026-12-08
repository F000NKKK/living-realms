package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.GuideScale;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Ray;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Owner-thread hover cache: unchanged draft, focused axis and camera ray need no new pick. */
public final class WandAxisHover {
    private static final Axis[] AXES = Axis.values();
    private WandUiAction.Coordinates previous;
    private Ray previousRay;
    private int previousField;
    private GuideScale previousScale = GuideScale.NEAR;
    private Option<Axis> result = none();

    public Option<Axis> update(Option<WandUiAction.Coordinates> points, int field, Option<Ray> ray) {
        return update(points, field, ray, GuideScale.NEAR);
    }

    public Option<Axis> update(Option<WandUiAction.Coordinates> points, int field, Option<Ray> ray, GuideScale scale) {
        if (!(points instanceof Some<WandUiAction.Coordinates>(var corners))
                || !(ray instanceof Some<Ray>(var cursor))) {
            clear();
            return result;
        }
        if (corners == previous && cursor == previousRay && previousField == field && previousScale == scale) {
            return result;
        }
        var anchor = field < WandCoordinateEditor.AXES ? corners.first() : corners.second();
        result = SpatialAxisManipulator.pick(cursor, anchor, AXES[field % WandCoordinateEditor.AXES], scale)
                .map(SpatialAxisManipulator.Hit::axis);
        previous = corners;
        previousRay = cursor;
        previousField = field;
        previousScale = scale;
        return result;
    }

    public Option<Axis> current() {
        return result;
    }

    public void clear() {
        previous = null;
        previousRay = null;
        result = none();
    }
}
