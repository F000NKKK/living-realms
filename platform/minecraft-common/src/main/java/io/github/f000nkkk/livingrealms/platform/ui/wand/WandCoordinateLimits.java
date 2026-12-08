package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Shared admission limits for coordinate-form hints and authoritative server validation. */
public final class WandCoordinateLimits {
    public static final int WORLD_LIMIT = 29_999_984;
    public static final long MAX_ZONE_VOLUME = 16_777_216L;

    public enum Admission {
        VALID, HORIZONTAL, HEIGHT, VOLUME
    }

    private WandCoordinateLimits() {}

    public static boolean allows(Cuboid bounds, int minY, int maxY) {
        return check(bounds, minY, maxY) == Admission.VALID;
    }

    /** The same ordered admission decision is used by the server and preview. */
    public static Admission check(Cuboid bounds, int minY, int maxY) {
        var min = bounds.min();
        var max = bounds.max();
        if (min.x() < -WORLD_LIMIT || max.x() > WORLD_LIMIT
                || min.z() < -WORLD_LIMIT || max.z() > WORLD_LIMIT) {
            return Admission.HORIZONTAL;
        }
        if (min.y() < minY || max.y() > maxY) {
            return Admission.HEIGHT;
        }
        return bounds.fitsVolume(MAX_ZONE_VOLUME) ? Admission.VALID : Admission.VOLUME;
    }
}
