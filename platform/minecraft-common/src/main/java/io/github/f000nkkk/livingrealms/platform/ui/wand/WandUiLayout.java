package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;

import static java.util.Objects.requireNonNull;

/** One immutable action/layout projection, rebuilt on snapshot or viewport changes. */
public final class WandUiLayout {

    private static final int MINIMUM_ACTION_WIDTH = 112;
    private static final int ACTION_HEIGHT = 20;
    private static final int ACTION_GAP = 4;

    private final List<WandUiAction> actions;
    private final UiGridLayout grid;

    public WandUiLayout(WandUiState state, int viewportWidth, int viewportHeight) {
        actions = requireNonNull(state).availableActions();
        grid = new UiGridLayout(viewportWidth, viewportHeight, actions.size(),
                MINIMUM_ACTION_WIDTH, ACTION_HEIGHT, ACTION_GAP);
    }

    public List<WandUiAction> actions() {
        return actions;
    }

    public UiGridLayout grid() {
        return grid;
    }
}
