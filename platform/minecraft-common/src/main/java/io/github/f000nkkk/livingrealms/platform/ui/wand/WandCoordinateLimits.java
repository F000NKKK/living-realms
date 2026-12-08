package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Shared admission limits for coordinate-form hints and authoritative server validation. */
public final class WandCoordinateLimits {
    public static final int WORLD_LIMIT = 29_999_984;
    public static final long MAX_ZONE_VOLUME = 16_777_216L;

    private WandCoordinateLimits() {}

    public static boolean allows(Cuboid bounds, int minY, int maxY) {
        var min = bounds.min();
        var max = bounds.max();
        return min.x() >= -WORLD_LIMIT && max.x() <= WORLD_LIMIT
                && min.z() >= -WORLD_LIMIT && max.z() <= WORLD_LIMIT
                && min.y() >= minY && max.y() <= maxY
                && bounds.fitsVolume(MAX_ZONE_VOLUME);
    }
}
