package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

import static java.util.Objects.requireNonNull;

/** Private complete replacement of one player's current dimension projection. */
public record ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay, long sequence,
        Option<UUID> surveyId, boolean founding) {
    public static final long FIRST_SEQUENCE = 1L;

    /** Local projection fixtures may use the initial sequence; network publishers must advance it. */
    public ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay) {
        this(dimension, overlay, FIRST_SEQUENCE, none());
    }

    public ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay, long sequence) {
        this(dimension, overlay, sequence, none());
    }

    public ZoneOverlayFrame(NamespacedId dimension, ZoneOverlay overlay, long sequence, Option<UUID> surveyId) {
        this(dimension, overlay, sequence, surveyId, false);
    }

    public static ZoneOverlayFrame founding(NamespacedId dimension, ZoneOverlay overlay, long sequence) {
        return new ZoneOverlayFrame(dimension, overlay, sequence, none(), true);
    }

    public ZoneOverlayFrame {
        requireNonNull(dimension);
        requireNonNull(overlay);
        requireNonNull(surveyId);
        if (founding && (surveyId.isSome() || overlay.outlines().size() > 1)) {
            throw new IllegalArgumentException("Invalid founding overlay");
        }
        if (sequence < FIRST_SEQUENCE) {
            throw new IllegalArgumentException("Invalid overlay sequence");
        }
    }
}
