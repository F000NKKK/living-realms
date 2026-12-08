package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Optional direct selection from the same authoritative actions as the HUD cycle controls. */
public record WandSelectorChoices(List<WandUiAction> modes, List<WandUiAction> types, int typeRow) {
    public enum Kind { MODE, TYPE }
    private static final int MODE_ROW = 0;
    private static final int CREATE_TYPE_ROW = 1;
    private static final int EDIT_TYPE_ROW = 2;
    private static final int NO_ROW = -1;

    public static WandSelectorChoices from(WandUiState state) {
        requireNonNull(state);
        var modes = new ArrayList<WandUiAction>();
        var types = new ArrayList<WandUiAction>();
        for (var action : state.availableActions()) {
            if (action instanceof WandUiAction.Mode) {
                modes.add(action);
            } else if (action instanceof WandUiAction.Type) {
                types.add(action);
            }
        }
        int row = switch (state.mode()) {
            case CREATE -> CREATE_TYPE_ROW;
            case EDIT -> EDIT_TYPE_ROW;
            case VIEW -> NO_ROW;
        };
        return new WandSelectorChoices(List.copyOf(modes), List.copyOf(types), row);
    }

    public List<WandUiAction> options(Kind kind) {
        return switch (kind) {
            case MODE -> modes;
            case TYPE -> types;
        };
    }

    public Option<Kind> atRow(int row) {
        if (row == MODE_ROW && !modes.isEmpty()) {
            return some(Kind.MODE);
        }
        if (row == typeRow && !types.isEmpty()) {
            return some(Kind.TYPE);
        }
        return none();
    }

    public int row(Kind kind) {
        return switch (kind) {
            case MODE -> MODE_ROW;
            case TYPE -> typeRow;
        };
    }
}
