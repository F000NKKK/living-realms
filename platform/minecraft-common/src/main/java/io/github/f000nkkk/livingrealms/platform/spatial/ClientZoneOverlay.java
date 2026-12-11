package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Client-thread state, replaced rather than incrementally patched by packets. */
public final class ClientZoneOverlay {

    public static final int TTL_TICKS = 40;
    private static final ZoneOverlay EMPTY = new ZoneOverlay(List.of());

    private static final ZoneRenderGeometry EMPTY_GEOMETRY = ZoneRenderGeometry.from(EMPTY);

    private Object worldIdentity;
    private long latestSequence;
    private ZoneOverlayFrame frame;
    private ZoneRenderGeometry geometry = EMPTY_GEOMETRY;
    private int remaining;

    /** Actual client world identity, not merely its dimension ID. Returns true on a scope transition. */
    public boolean enterWorld(Object world) {
        requireNonNull(world);
        if (worldIdentity == world) {
            return false;
        }
        clearFrame();
        worldIdentity = world;
        return true;
    }

    /** Ignore stale dimensions without revoking or renewing an already admitted live frame. */
    public boolean acceptForDimension(ZoneOverlayFrame next, NamespacedId currentDimension) {
        if (!next.dimension().equals(currentDimension) || next.sequence() <= latestSequence) {
            return false;
        }
        accept(next);
        latestSequence = next.sequence();
        return true;
    }

    public void accept(ZoneOverlayFrame next) {
        requireNonNull(next);
        if (frame == null || !next.dimension().equals(frame.dimension()) || !next.overlay().equals(frame.overlay())) {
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
            clearFrame();
        }
    }

    public ZoneOverlay visible() {
        return frame == null ? EMPTY : frame.overlay();
    }

    /** Identity is retired with the same frame and TTL as its authorized geometry. */
    public Option<UUID> surveyId() {
        return frame == null ? none() : frame.surveyId();
    }

    public boolean founding() {
        return frame != null && frame.founding();
    }

    public ZoneRenderGeometry geometry() {
        return geometry;
    }

    /** Suspend the projection but retain the connection watermark. */
    public void suspend() {
        worldIdentity = null;
        clearFrame();
    }

    public void clear() {
        latestSequence = 0;
        suspend();
    }

    private void clearFrame() {
        frame = null;
        geometry = EMPTY_GEOMETRY;
        remaining = 0;
    }
}
