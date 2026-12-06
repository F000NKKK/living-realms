package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Private complete replacement of one player's current dimension projection. */
public record ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay) {
    public ZoneOverlayFrame {
        requireNonNull(dimension);
        requireNonNull(overlay);
    }
}
