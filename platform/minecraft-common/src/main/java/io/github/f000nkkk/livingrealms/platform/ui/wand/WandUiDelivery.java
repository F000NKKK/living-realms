package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

import static java.util.Objects.requireNonNull;

/** An explicit open intent or a refresh of an already open wand screen. */
public record WandUiDelivery(Kind kind, UUID session, WandUiState state, Option<UiActionFeedback> feedback, long sequence) {

    public static final long FIRST_SEQUENCE = 1L;

    public enum Kind { REFRESH, OPEN, HUD_OPEN, ADVANCED_OPEN }

    public WandUiDelivery {
        requireNonNull(kind);
        requireNonNull(session);
        requireNonNull(state);
        requireNonNull(feedback);
        if (sequence < FIRST_SEQUENCE) {
            throw new IllegalArgumentException("Invalid UI delivery sequence");
        }
        if (kind != Kind.REFRESH && feedback.isSome()) {
            throw new IllegalArgumentException("Opening cannot acknowledge an earlier action");
        }
    }

    public WandUiDelivery(Kind kind, UUID session, WandUiState state, Option<UiActionFeedback> feedback) {
        this(kind, session, state, feedback, FIRST_SEQUENCE);
    }

    public WandUiDelivery(boolean open, UUID session, WandUiState state, Option<UiActionFeedback> feedback, long sequence) {
        this(open ? Kind.OPEN : Kind.REFRESH, session, state, feedback, sequence);
    }

    public WandUiDelivery(boolean open, UUID session, WandUiState state, Option<UiActionFeedback> feedback) {
        this(open ? Kind.OPEN : Kind.REFRESH, session, state, feedback);
    }

    public WandUiDelivery(boolean open, UUID session, WandUiState state) {
        this(open, session, state, none());
    }

    public boolean open() {
        return kind != Kind.REFRESH;
    }
}
