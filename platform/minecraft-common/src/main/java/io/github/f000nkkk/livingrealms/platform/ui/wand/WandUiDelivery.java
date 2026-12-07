package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

import static java.util.Objects.requireNonNull;

/** An explicit open intent or a refresh of an already open wand screen. */
public record WandUiDelivery(boolean open, UUID session, WandUiState state, Option<UiActionFeedback> feedback) {

    public WandUiDelivery {
        requireNonNull(session);
        requireNonNull(state);
        requireNonNull(feedback);
        if (open && feedback.isSome()) {
            throw new IllegalArgumentException("Opening cannot acknowledge an earlier action");
        }
    }

    public WandUiDelivery(boolean open, UUID session, WandUiState state) {
        this(open, session, state, none());
    }
}
