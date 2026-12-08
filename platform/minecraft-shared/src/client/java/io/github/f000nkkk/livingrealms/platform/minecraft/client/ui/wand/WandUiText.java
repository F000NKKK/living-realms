package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientSurveyDownload;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import net.minecraft.network.chat.Component;

/** Wand-specific localized presentation; the shared renderer never interprets actions. */
final class WandUiText {

    private static final String KEY = "gui.livingrealms.realm.";
    private static final String MODE_KEY = "mode.livingrealms.realm.";
    private static final String TYPE_KEY = "zone_type.";
    private static final String LAYER_KEY = "layer.";

    private WandUiText() {}

    static Component title() {
        return message("title");
    }

    static Component detailsTitle() {
        return message("screen_details_title", title());
    }

    static Component readerTitle() {
        return message("screen_reader_title");
    }

    static Component readerStatus(int first, int last, int count) {
        return message("screen_reader_status", first, last, count);
    }

    static List<Component> details(WandUiState state, List<Component> summary) {
        var lines = new ArrayList<>(summary);
        lines.add(message("screen_reader_actions"));
        state.advancedActions().forEach(action -> lines.add(action(action)));
        return List.copyOf(lines);
    }

    static Component status(WandClientUi ui) {
        if (ui.timedOut()) {
            return message("screen_timeout");
        }
        if (ui.awaitingState()) {
            return message("screen_pending");
        }
        if (ui.state().isNone()) {
            return message("screen_unavailable");
        }
        return ui.feedback().match(result -> message(switch (result.outcome()) {
            case ACCEPTED -> "screen_action_accepted";
            case REJECTED -> "screen_action_rejected";
            case STALE -> "screen_action_stale";
            case FAILED -> "screen_action_failed";
        }), () -> message("screen_ready"));
    }

    static boolean warning(WandClientUi ui) {
        return ui.timedOut() || (!ui.awaitingState() && ui.feedback().isSomeAnd(
                result -> result.outcome() != UiActionFeedback.Outcome.ACCEPTED));
    }

    static Component confirmationTitle() {
        return message("delete_title");
    }

    static List<Component> confirmationSummary(WandUiState state) {
        return state.target().match(target -> List.of(
                message("delete_warning", label(TYPE_KEY, target.type()),
                        point(target.bounds().min()), point(target.bounds().max())),
                message("screen_delete_identity", target.id().toString(), target.revision().value())),
                List::of);
    }

    static Component confirmationAction(WandUiAction action) {
        return action == WandUiAction.Simple.OPEN ? Component.translatable("gui.cancel") : action(action);
    }

    static Component confirmationTooSmall() {
        return message("screen_delete_enlarge");
    }

    static Component action(WandUiAction action) {
        return switch (action) {
            case WandUiAction.Coordinates ignored -> message("coordinates_title");
            case WandUiAction.Mode change -> mode(change.mode());
            case WandUiAction.Type type -> label(TYPE_KEY, type.id());
            case WandUiAction.Layer layer -> message(layer.visible() ? "show_layer" : "hide_layer",
                    label(LAYER_KEY, layer.id()));
            case WandUiAction.Simple simple -> message(switch (simple) {
                case OPEN -> "screen_reload";
                case CLOSE, HELLO, RECOVER, HUD_OPEN, ADVANCED_OPEN -> "screen_close";
                case CREATE -> "create";
                case CLEAR_SELECTION -> "clear_selection";
                case CLEAR_TARGET -> "clear_target";
                case RESET_LAYERS -> "reset_layers";
            });
            case WandUiAction.Target target -> message(switch (target.operation()) {
                case INSPECT -> "inspect";
                case BEGIN_EDIT -> "begin";
                case CANCEL_EDIT -> "cancel";
                case CONFIRM_EDIT -> "confirm";
                case REFRESH -> "refresh";
                case CAPTURE_SAMPLE -> "capture_sample";
                case REQUEST_DELETE -> "delete";
                case DELETE -> "delete_confirm";
            });
        };
    }

    static List<Component> hudSettings(WandUiState state) {
        var lines = new ArrayList<Component>();
        lines.add(mode(state.mode()));
        WandHudControls.currentType(state).inspect(type -> lines.add(label(TYPE_KEY, type)));
        return List.copyOf(lines);
    }

    static List<Component> hudContext(WandUiState state, Option<WandUiState.Layer> layer) {
        var lines = new ArrayList<Component>();
        lines.add(message("hud_context"));
        if (state.mode() == RealmWandMode.CREATE) {
            state.selectionPreview().match(bounds -> {
                lines.add(message("hud_min_corner", point(bounds.min())));
                if (state.selectionComplete()) {
                    lines.add(message("hud_max_corner", point(bounds.max())));
                }
                return true;
            }, () -> lines.add(message("screen_selection_empty")));
        } else {
            lines.add(state.target().match(target -> label(TYPE_KEY, target.type()),
                    () -> message("screen_target_empty")));
        }
        long visible = state.layers().stream().filter(WandUiState.Layer::visible).count();
        lines.add(message("screen_layers", visible, state.layers().size()));
        layer.inspect(value -> lines.add(hudLayer(value)));
        return List.copyOf(lines);
    }

    static Component surveyStatus(ClientSurveyDownload.Status status) {
        return switch (status.state()) {
            case IDLE -> message("survey_idle");
            case READY, WAITING -> status.progress().match(progress ->
                    message("survey_loading_count", progress.committed(), progress.total()),
                    () -> message("survey_loading"));
            case COMPLETE -> message("survey_complete");
            case FAILED -> message("survey_failed");
        };
    }

    static Component hudLayer(WandUiState.Layer layer) {
        return message(layer.visible() ? "hud_layer_visible" : "hud_layer_hidden", label(LAYER_KEY, layer.id()));
    }

    static Component hintLabel(String key) {
        return message(key);
    }

    static Component keyHint(Component key, Component action) {
        return message("hud_hint_key", key, action);
    }

    static Component wheelHint(Component modifier) {
        return message("hud_hint_wheel", modifier);
    }

    static Component pairedKeys(Component next, Component previous) {
        return message("hud_hint_pair", next, previous);
    }

    static Component hudNotice(WandUiState state) {
        return WandHudControls.currentType(state).match(type ->
                message("hud_notice", mode(state.mode()), label(TYPE_KEY, type)), () -> mode(state.mode()));
    }

    static List<Component> advancedSummary(WandUiState state) {
        var lines = summary(state);
        return switch (state.mode()) {
            case CREATE -> List.of(lines.get(0), lines.get(1), lines.get(2), lines.getLast());
            case VIEW -> List.of(lines.get(0), lines.get(3), lines.getLast());
            case EDIT -> state.draft().isSome() ? List.of(lines.get(0), lines.get(3), lines.get(4), lines.getLast())
                    : List.of(lines.get(0), lines.get(3), lines.getLast());
        };
    }

    static List<Component> summary(WandUiState state) {
        var lines = new ArrayList<Component>();
        lines.add(message("current_mode", mode(state.mode())));
        lines.add(message("current_type", label(TYPE_KEY, state.selectedType())));
        lines.add(state.selectionPreview().match(bounds -> message(
                state.selectionComplete() ? "screen_selection_complete" : "screen_selection_partial",
                point(bounds.min()), point(bounds.max())), () -> message("screen_selection_empty")));
        lines.add(state.target().match(target -> message("target", label(TYPE_KEY, target.type()),
                target.revision().value(), point(target.bounds().min()), point(target.bounds().max())),
                () -> message("screen_target_empty")));
        state.draft().inspect(draft -> lines.add(message("screen_draft", label(TYPE_KEY, draft.type()),
                point(draft.bounds().min()), point(draft.bounds().max()))));
        long visible = state.layers().stream().filter(WandUiState.Layer::visible).count();
        lines.add(message("screen_layers", visible, state.layers().size()));
        return List.copyOf(lines);
    }

    private static Component point(BlockPoint point) {
        return message("screen_point", point.x(), point.y(), point.z());
    }

    private static Component mode(RealmWandMode mode) {
        return Component.translatable(MODE_KEY + mode.name().toLowerCase(Locale.ROOT));
    }

    private static Component label(String category, NamespacedId id) {
        return Component.translatableWithFallback(category + id.namespace() + "." + id.path(), id.path());
    }

    private static Component message(String key, Object... args) {
        return Component.translatable(KEY + key, args);
    }
}
