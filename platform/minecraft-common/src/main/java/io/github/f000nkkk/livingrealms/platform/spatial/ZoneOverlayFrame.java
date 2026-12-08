package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Private complete replacement of one player's current dimension projection. */
public record ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay, long sequence) {
    public static final long FIRST_SEQUENCE = 1L;

    /** Local projection fixtures may use the initial sequence; network publishers must advance it. */
    public ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay) {
        this(dimension, overlay, FIRST_SEQUENCE);
    }

    public ZoneOverlayFrame {
        requireNonNull(dimension);
        requireNonNull(overlay);
        if (sequence < FIRST_SEQUENCE) {
            throw new IllegalArgumentException("Invalid overlay sequence");
        }
    }
}
