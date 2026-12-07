package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiCycleSelector;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** HUD selection intents derived from authoritative state, without local domain mutation. */
public final class WandHudControls {
    private static final List<RealmWandMode> MODES = List.of(
            RealmWandMode.CREATE, RealmWandMode.VIEW, RealmWandMode.EDIT);

    private WandHudControls() {}

    public static Option<NamespacedId> currentType(WandUiState state) {
        return switch (requireNonNull(state).mode()) {
            case CREATE -> some(state.selectedType());
            case VIEW -> none();
            case EDIT -> state.draft().map(WandUiState.Draft::type);
        };
    }

    public static Option<WandUiAction> cycleMode(WandUiState state, boolean forward) {
        if (requireNonNull(state).deleteConfirmation()) {
            return none();
        }
        return UiCycleSelector.step(MODES, state.mode(), forward)
                .<WandUiAction>map(WandUiAction.Mode::new);
    }

    public static Option<WandUiAction> cycleType(WandUiState state, boolean forward) {
        return currentType(state).andThen(selected -> UiCycleSelector.step(state.types(), selected, forward))
                .<WandUiAction>map(type -> new WandUiAction.Type(type, state.mode() == RealmWandMode.EDIT));
    }
}
