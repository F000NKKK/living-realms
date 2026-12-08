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

    public enum Gesture { PRIMARY, CANCEL, REFRESH_TARGET, RESET_LAYERS }

    private WandHudControls() {}

    /** Keep this scope restriction shared by client and server; domain authorization remains separate. */
    public static boolean allows(WandUiAction action) {
        return switch (requireNonNull(action)) {
            case WandUiAction.Mode ignored -> true;
            case WandUiAction.Type ignored -> true;
            case WandUiAction.Layer ignored -> true;
            case WandUiAction.Coordinates ignored -> false;
            case WandUiAction.Simple simple -> switch (simple) {
                case CREATE, CLEAR_SELECTION, CLEAR_TARGET, RESET_LAYERS -> true;
                case OPEN, CLOSE, HELLO, RECOVER, HUD_OPEN, ADVANCED_OPEN -> false;
            };
            case WandUiAction.Target target -> switch (target.operation()) {
                case INSPECT, BEGIN_EDIT, CONFIRM_EDIT, CANCEL_EDIT, REFRESH -> true;
                case REQUEST_DELETE, DELETE, CAPTURE_SAMPLE -> false;
            };
        };
    }

    /** Resolve only actions present in the authoritative snapshot. */
    public static Option<WandUiAction> resolve(WandUiState state, Gesture gesture) {
        requireNonNull(state);
        requireNonNull(gesture);
        if (state.deleteConfirmation()) {
            return none();
        }
        Option<WandUiAction> candidate = switch (gesture) {
            case PRIMARY -> switch (state.mode()) {
                case CREATE -> some(WandUiAction.Simple.CREATE);
                case VIEW -> targetAction(state, WandUiAction.Operation.INSPECT);
                case EDIT -> targetAction(state, state.draft().isSome()
                        ? WandUiAction.Operation.CONFIRM_EDIT : WandUiAction.Operation.BEGIN_EDIT);
            };
            case CANCEL -> switch (state.mode()) {
                case CREATE -> some(WandUiAction.Simple.CLEAR_SELECTION);
                case VIEW -> some(WandUiAction.Simple.CLEAR_TARGET);
                case EDIT -> state.draft().isSome()
                        ? targetAction(state, WandUiAction.Operation.CANCEL_EDIT)
                        : some(WandUiAction.Simple.CLEAR_TARGET);
            };
            case REFRESH_TARGET -> targetAction(state, WandUiAction.Operation.REFRESH);
            case RESET_LAYERS -> some(WandUiAction.Simple.RESET_LAYERS);
        };
        return candidate.filter(state.availableActions()::contains);
    }

    private static Option<WandUiAction> targetAction(WandUiState state, WandUiAction.Operation operation) {
        return state.target().map(target -> target.action(operation));
    }

    /** Prefer the selected ID, falling back to the first advertised layer when the catalog changes. */
    public static Option<WandUiState.Layer> currentLayer(WandUiState state, Option<NamespacedId> selected) {
        requireNonNull(state);
        requireNonNull(selected);
        if (state.deleteConfirmation() || state.layers().isEmpty()) {
            return none();
        }
        for (var layer : state.layers()) {
            if (selected.isSomeAnd(layer.id()::equals)) {
                return some(layer);
            }
        }
        return some(state.layers().getFirst());
    }

    /** Local cursor movement only; it does not spend a server ticket. */
    public static Option<NamespacedId> cycleLayer(WandUiState state, Option<NamespacedId> selected, boolean forward) {
        return currentLayer(state, selected).andThen(layer -> UiCycleSelector.step(
                state.layers().stream().map(WandUiState.Layer::id).toList(), layer.id(), forward));
    }

    /** Send an explicit visibility value from the authoritative snapshot, not a replay-sensitive toggle. */
    public static Option<WandUiAction> toggleLayer(WandUiState state, Option<NamespacedId> selected) {
        return currentLayer(state, selected)
                .<WandUiAction>map(layer -> new WandUiAction.Layer(layer.id(), !layer.visible()))
                .filter(state.availableActions()::contains);
    }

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
