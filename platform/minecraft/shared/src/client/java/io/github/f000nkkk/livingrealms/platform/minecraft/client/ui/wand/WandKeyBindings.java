package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import net.minecraft.network.chat.Component;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import static java.util.Objects.requireNonNull;

/** One set of configurable controls and one input dispatcher shared by all loaders. */
public final class WandKeyBindings {
    public static final Identifier CATEGORY_ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, "wand");
    private static final String PREFIX = "key.livingrealms.wand.";

    private final WandClientUi ui;
    private final KeyMapping modeModifier;
    private final KeyMapping typeModifier;
    private final KeyMapping nextMode;
    private final KeyMapping previousMode;
    private final KeyMapping nextType;
    private final KeyMapping previousType;
    private final KeyMapping primary;
    private final KeyMapping cancel;
    private final KeyMapping refreshTarget;
    private final KeyMapping resetLayers;
    private final KeyMapping nextLayer;
    private final KeyMapping previousLayer;
    private final KeyMapping toggleLayer;
    private final KeyMapping advanced;
    private final KeyMapping toggleSurvey;
    private final KeyMapping refreshSurvey;

    public WandKeyBindings(WandClientUi ui, KeyMapping.Category category) {
        this.ui = requireNonNull(ui);
        requireNonNull(category);
        modeModifier = key("mode_modifier", InputConstants.KEY_LCONTROL, category);
        typeModifier = key("type_modifier", InputConstants.KEY_LALT, category);
        nextMode = key("next_mode", InputConstants.KEY_K, category);
        previousMode = key("previous_mode", InputConstants.KEY_J, category);
        nextType = key("next_type", InputConstants.KEY_U, category);
        previousType = key("previous_type", InputConstants.KEY_Y, category);
        primary = key("primary", InputConstants.KEY_G, category);
        cancel = key("cancel", InputConstants.KEY_H, category);
        refreshTarget = key("refresh_target", InputConstants.UNKNOWN.getValue(), category);
        resetLayers = key("reset_layers", InputConstants.UNKNOWN.getValue(), category);
        nextLayer = key("next_layer", InputConstants.KEY_V, category);
        previousLayer = key("previous_layer", InputConstants.UNKNOWN.getValue(), category);
        toggleLayer = key("toggle_layer", InputConstants.KEY_B, category);
        advanced = key("advanced", InputConstants.KEY_N, category);
        toggleSurvey = key("toggle_survey", InputConstants.UNKNOWN.getValue(), category);
        refreshSurvey = key("refresh_survey", InputConstants.UNKNOWN.getValue(), category);
    }

    private static KeyMapping key(String name, int defaultKey, KeyMapping.Category category) {
        return new KeyMapping(PREFIX + name, InputConstants.Type.KEYBOARD, defaultKey, category);
    }

    public void register(Consumer<KeyMapping> registrar) {
        requireNonNull(registrar);
        List.of(modeModifier, typeModifier, nextMode, previousMode, nextType, previousType,
                primary, cancel, refreshTarget, resetLayers, nextLayer, previousLayer, toggleLayer, advanced,
                toggleSurvey, refreshSurvey)
                .forEach(registrar);
    }

    /** Read actual mappings on HUD projection refresh, never duplicate the configured key names. */
    public List<Component> hudHints(WandUiState state) {
        requireNonNull(state);
        var lines = new ArrayList<Component>();
        appendGesture(lines, state, WandHudControls.Gesture.PRIMARY, primary);
        appendGesture(lines, state, WandHudControls.Gesture.CANCEL, cancel);
        if (!state.deleteConfirmation()) {
            appendBound(lines, advanced, WandUiText.hintLabel("hud_hint_advanced"));
        }
        if (WandHudControls.cycleMode(state, true).isSome()) {
            appendCycle(lines, "hud_hint_mode", modeModifier, nextMode, previousMode);
        }
        if (WandHudControls.cycleType(state, true).isSome()) {
            appendCycle(lines, "hud_hint_type", typeModifier, nextType, previousType);
        }
        if (ui.selectedHudLayer(state).isSome()) {
            if (state.layers().size() > 1) {
                appendCycleKeys(lines, WandUiText.hintLabel("hud_hint_layer"), nextLayer, previousLayer);
            }
            appendBound(lines, toggleLayer, WandUiText.hintLabel("hud_hint_visibility"));
        }
        appendGesture(lines, state, WandHudControls.Gesture.REFRESH_TARGET, refreshTarget);
        appendGesture(lines, state, WandHudControls.Gesture.RESET_LAYERS, resetLayers);
        if (ui.surveyContext(Minecraft.getInstance()).isSome()) {
            appendBound(lines, toggleSurvey, WandUiText.hintLabel(ui.surveyEnabled()
                    ? "hud_hint_survey_hide" : "hud_hint_survey_show"));
            if (ui.surveyEnabled()) {
                appendBound(lines, refreshSurvey, WandUiText.hintLabel("hud_hint_survey_refresh"));
            }
        }
        return List.copyOf(lines);
    }

    private static void appendGesture(List<Component> lines, WandUiState state,
            WandHudControls.Gesture gesture, KeyMapping mapping) {
        WandHudControls.resolve(state, gesture).inspect(action ->
                appendBound(lines, mapping, WandUiText.action(action)));
    }

    /** Abbreviate actual bound modifier IDs; other keys use vanilla localized names. */
    private static Component compactKey(KeyMapping mapping) {
        return switch (mapping.saveString()) {
            case "key.keyboard.left.control" -> WandUiText.hintLabel("hud_key_left_ctrl");
            case "key.keyboard.right.control" -> WandUiText.hintLabel("hud_key_right_ctrl");
            case "key.keyboard.left.alt" -> WandUiText.hintLabel("hud_key_left_alt");
            case "key.keyboard.right.alt" -> WandUiText.hintLabel("hud_key_right_alt");
            case "key.keyboard.left.shift" -> WandUiText.hintLabel("hud_key_left_shift");
            case "key.keyboard.right.shift" -> WandUiText.hintLabel("hud_key_right_shift");
            default -> mapping.getTranslatedKeyMessage();
        };
    }

    private static void appendBound(List<Component> lines, KeyMapping mapping, Component label) {
        if (!mapping.isUnbound()) {
            lines.add(WandUiText.keyHint(compactKey(mapping), label));
        }
    }

    private static void appendCycle(List<Component> lines, String labelKey,
            KeyMapping modifier, KeyMapping next, KeyMapping previous) {
        var label = WandUiText.hintLabel(labelKey);
        if (!modifier.isUnbound()) {
            lines.add(WandUiText.keyHint(WandUiText.wheelHint(compactKey(modifier)), label));
        } else {
            appendCycleKeys(lines, label, next, previous);
        }
    }

    private static void appendCycleKeys(List<Component> lines, Component label,
            KeyMapping next, KeyMapping previous) {
        if (!next.isUnbound() && !previous.isUnbound()) {
            lines.add(WandUiText.keyHint(WandUiText.pairedKeys(compactKey(next), compactKey(previous)), label));
        } else if (!next.isUnbound()) {
            appendBound(lines, next, label);
        } else {
            appendBound(lines, previous, label);
        }
    }

    /** Consume queued clicks even in menus; never replay them when gameplay resumes. */
    public void tick(Minecraft client) {
        drain(modeModifier);
        drain(typeModifier);
        boolean modeNext = drain(nextMode);
        boolean modePrevious = drain(previousMode);
        boolean typeNext = drain(nextType);
        boolean typePrevious = drain(previousType);
        boolean primaryClicked = drain(primary);
        boolean cancelClicked = drain(cancel);
        boolean refreshClicked = drain(refreshTarget);
        boolean resetClicked = drain(resetLayers);
        boolean layerNext = drain(nextLayer);
        boolean layerPrevious = drain(previousLayer);
        boolean layerToggle = drain(toggleLayer);
        boolean advancedClicked = drain(advanced);
        boolean surveyToggle = drain(toggleSurvey);
        boolean surveyRefresh = drain(refreshSurvey);
        if (!eligible(client) || ui.awaitingState()) {
            return;
        }
        // Opposite clicks cancel. If both families are requested in one tick, mode takes priority.
        if (cancelClicked) {
            gesture(WandHudControls.Gesture.CANCEL);
        } else if (advancedClicked) {
            ui.requestAdvanced();
        } else if (primaryClicked) {
            gesture(WandHudControls.Gesture.PRIMARY);
        } else if (refreshClicked) {
            gesture(WandHudControls.Gesture.REFRESH_TARGET);
        } else if (surveyToggle) {
            ui.toggleSurvey();
        } else if (surveyRefresh) {
            ui.requestSurveyRefresh();
        } else if (resetClicked) {
            gesture(WandHudControls.Gesture.RESET_LAYERS);
        } else if (layerToggle) {
            ui.toggleHudLayer();
        } else if (layerNext != layerPrevious) {
            ui.cycleHudLayer(layerNext);
        } else if (modeNext != modePrevious) {
            cycle(true, modeNext);
        } else if (typeNext != typePrevious) {
            cycle(false, typeNext);
        }
    }

    /** Called only by the loader's in-world scroll event. True means cancel vanilla hotbar scroll. */
    public boolean scroll(double vertical) {
        var client = Minecraft.getInstance();
        if (!Double.isFinite(vertical) || vertical == 0 || !eligible(client)) {
            return false;
        }
        boolean mode = modeModifier.isDown();
        boolean type = typeModifier.isDown();
        if (mode == type) {
            return false;
        }
        return ui.hudState().isSomeAnd(state -> {
            var action = mode ? WandHudControls.cycleMode(state, vertical > 0)
                    : WandHudControls.cycleType(state, vertical > 0);
            if (action.isNone()) {
                return false;
            }
            if (!ui.awaitingState()) {
                action.inspect(ui::submitHud);
            }
            // Keep the wand selected while its applicable modifier gesture is held.
            return true;
        });
    }

    private void gesture(WandHudControls.Gesture gesture) {
        ui.hudState().inspect(state -> WandHudControls.resolve(state, gesture).inspect(ui::submitHud));
    }

    private void cycle(boolean mode, boolean forward) {
        ui.hudState().inspect(state -> {
            var action = mode ? WandHudControls.cycleMode(state, forward)
                    : WandHudControls.cycleType(state, forward);
            action.inspect(ui::submitHud);
        });
    }

    private static boolean eligible(Minecraft client) {
        return client.player != null && !client.player.isSpectator()
                && client.gui.screen() == null && client.gui.overlay() == null;
    }

    private static boolean drain(KeyMapping key) {
        boolean clicked = false;
        while (key.consumeClick()) {
            clicked = true;
        }
        return clicked;
    }
}
