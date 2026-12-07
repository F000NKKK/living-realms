package io.github.f000nkkk.livingrealms.platform.ui.wand;

import static java.util.Objects.requireNonNull;

/** An explicit open intent or a refresh of an already open wand screen. */
public record WandUiDelivery(boolean open, WandUiState state) {

    public WandUiDelivery {
        requireNonNull(state);
    }
}
