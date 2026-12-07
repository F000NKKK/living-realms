package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Client-thread state, replaced rather than incrementally patched by packets. */
public final class ClientZoneOverlay {

    public static final int TTL_TICKS = 40;
    private static final ZoneOverlay EMPTY = new ZoneOverlay(List.of());

    private static final ZoneRenderGeometry EMPTY_GEOMETRY = ZoneRenderGeometry.from(EMPTY);

    private ZoneOverlayFrame frame;
    private ZoneRenderGeometry geometry = EMPTY_GEOMETRY;
    private int remaining;

    public void accept(ZoneOverlayFrame next) {
        requireNonNull(next);
        if (!next.equals(frame)) {
            geometry = frame != null && frame.dimension().equals(next.dimension())
                    ? ZoneRenderGeometry.reconcile(next.overlay(), frame.overlay(), geometry)
                    : ZoneRenderGeometry.from(next.overlay());
        }
        frame = next;
        remaining = TTL_TICKS;
    }

    public void tick(NamespacedId dimension, boolean holdingWand) {
        if (frame == null) {
            return;
        }
        if (!holdingWand || !frame.dimension().equals(dimension) || --remaining <= 0) {
            clear();
        }
    }

    public ZoneOverlay visible() {
        return frame == null ? EMPTY : frame.overlay();
    }

    public ZoneRenderGeometry geometry() {
        return geometry;
    }

    public void clear() {
        frame = null;
        geometry = EMPTY_GEOMETRY;
        remaining = 0;
    }
}
