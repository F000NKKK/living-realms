package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Optional direct selection from the same authoritative actions as the HUD cycle controls. */
public record WandSelectorChoices(List<WandUiAction> modes, List<WandUiAction> types, int typeRow,
        List<WandUiAction> layers, int layerRow) {
    public enum Kind { MODE, TYPE, LAYER }
    private static final int MODE_ROW = 0;
    private static final int CREATE_TYPE_ROW = 1;
    private static final int EDIT_TYPE_ROW = 2;
    private static final int NO_ROW = -1;
    private static final int LAYERS_AFTER_TWO_ROWS = 2;
    private static final int LAYERS_AFTER_THREE_ROWS = 3;

    public static WandSelectorChoices from(WandUiState state) {
        requireNonNull(state);
        var modes = new ArrayList<WandUiAction>();
        var types = new ArrayList<WandUiAction>();
        var layers = new ArrayList<WandUiAction>();
        for (var action : state.availableActions()) {
            if (action instanceof WandUiAction.Mode) {
                modes.add(action);
            } else if (action instanceof WandUiAction.Type) {
                types.add(action);
            } else if (action instanceof WandUiAction.Layer) {
                layers.add(action);
            }
        }
        int row = switch (state.mode()) {
            case CREATE -> CREATE_TYPE_ROW;
            case EDIT -> EDIT_TYPE_ROW;
            case VIEW -> NO_ROW;
        };
        if (!layers.isEmpty()) {
            layers.add(WandUiAction.Simple.RESET_LAYERS);
        }
        int layerRow = switch (state.mode()) {
            case CREATE -> LAYERS_AFTER_THREE_ROWS;
            case VIEW -> LAYERS_AFTER_TWO_ROWS;
            case EDIT -> state.draft().isSome() ? LAYERS_AFTER_THREE_ROWS : LAYERS_AFTER_TWO_ROWS;
        };
        return new WandSelectorChoices(List.copyOf(modes), List.copyOf(types), row, List.copyOf(layers), layerRow);
    }

    public List<WandUiAction> options(Kind kind) {
        return switch (kind) {
            case MODE -> modes;
            case TYPE -> types;
            case LAYER -> layers;
        };
    }

    public Option<Kind> atRow(int row) {
        if (row == MODE_ROW && !modes.isEmpty()) {
            return some(Kind.MODE);
        }
        if (row == typeRow && !types.isEmpty()) {
            return some(Kind.TYPE);
        }
        if (row == layerRow && !layers.isEmpty()) {
            return some(Kind.LAYER);
        }
        return none();
    }

    public int row(Kind kind) {
        return switch (kind) {
            case MODE -> MODE_ROW;
            case TYPE -> typeRow;
            case LAYER -> layerRow;
        };
    }
}
