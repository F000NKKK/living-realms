package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiActionGrid;

import static java.util.Objects.requireNonNull;

/** One immutable action/layout projection, rebuilt on snapshot or viewport changes. */
public final class WandUiLayout {

    private final List<WandUiAction> actions;
    private final UiGridLayout grid;

    public WandUiLayout(WandUiState state, int viewportWidth, int viewportHeight, UiMetrics metrics) {
        this(requireNonNull(state).availableActions(), viewportWidth, viewportHeight, metrics);
    }

    public static WandUiLayout advanced(WandUiState state, int viewportWidth, int viewportHeight, UiMetrics metrics) {
        return new WandUiLayout(requireNonNull(state).advancedActions(), viewportWidth, viewportHeight, metrics);
    }

    private WandUiLayout(List<WandUiAction> actions, int viewportWidth, int viewportHeight, UiMetrics metrics) {
        this.actions = List.copyOf(actions);
        requireNonNull(metrics);
        grid = new UiGridLayout(viewportWidth, viewportHeight, actions.size(),
                metrics.minimumActionWidth(), metrics.actionHeight(), metrics.gap());
    }

    public List<WandUiAction> actions() {
        return actions;
    }

    /** Create input state once per screen projection; the screen owns its lifetime. */
    public UiActionGrid<WandUiAction> interaction() {
        return new UiActionGrid<>(actions, grid);
    }

    public UiGridLayout grid() {
        return grid;
    }
}
