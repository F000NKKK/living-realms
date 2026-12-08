package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static java.util.Objects.requireNonNull;

/** One form-local preview, with no network or world reads and no allocations on unchanged input. */
public final class WandCoordinatePreview {
    public static final int PREVIEW_COLOR = 0x93c5fd;
    public static final ZoneRenderGeometry EMPTY = new ZoneRenderGeometry(List.of());

    private Option<Cuboid> previous = none();
    private int previousMinY;
    private int previousMaxY;
    private ZoneRenderGeometry geometry = EMPTY;
    private Option<WandCoordinateLimits.Admission> admission = none();

    /** Absent means the form is incomplete; otherwise the precise cached admission result. */
    public Option<WandCoordinateLimits.Admission> admission() {
        return admission;
    }

    public ZoneRenderGeometry update(Option<Cuboid> bounds, int minY, int maxY) {
        requireNonNull(bounds);
        if (previous.equals(bounds) && previousMinY == minY && previousMaxY == maxY) {
            return geometry;
        }
        previous = bounds;
        previousMinY = minY;
        previousMaxY = maxY;
        admission = bounds.map(value -> WandCoordinateLimits.check(value, minY, maxY));
        geometry = bounds.filter(value -> admission.isSomeAnd(result -> result == WandCoordinateLimits.Admission.VALID))
                .map(value -> ZoneRenderGeometry.from(new ZoneOverlay(
                        List.of(new ZoneOverlay.Outline(value, PREVIEW_COLOR)))))
                .unwrapOr(EMPTY);
        return geometry;
    }
}
