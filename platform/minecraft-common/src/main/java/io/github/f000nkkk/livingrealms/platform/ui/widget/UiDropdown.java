package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded single-column popup; delegates capture, focus and scrolling to the shared action grid. */
public record UiDropdown<A extends UiAction>(int x, int y, int width, int height,
        int contentX, int contentY, int actionY, int actionWidth, int actionHeight,
        int indicatorWidth, UiActionGrid<A> input) {

    private static final int MAX_WIDTH = 380;
    private static final int MAX_ROWS = 6;
    private static final int INDICATOR_WIDTH = 4;

    public static int minimumWidth(UiMetrics metrics) {
        return metrics.minimumActionWidth() + 2 * metrics.panelPadding() + metrics.gap() + INDICATOR_WIDTH;
    }

    public static <A extends UiAction> Option<UiDropdown<A>> fit(List<A> choices, int viewportWidth,
            int viewportHeight, int anchorX, int anchorY, int preferredWidth, UiMetrics metrics) {
        int pad = metrics.panelPadding();
        int gap = metrics.gap();
        int row = metrics.actionHeight();
        int width = Math.min(Math.min(preferredWidth, MAX_WIDTH), viewportWidth - 2 * pad);
        int available = viewportHeight - 4 * pad - row - gap;
        int rows = Math.min(Math.min(MAX_ROWS, choices.size()), (available + gap) / (row + gap));
        int indicator = choices.size() > rows ? INDICATOR_WIDTH : 0;
        int actionWidth = width - 2 * pad - (indicator == 0 ? 0 : gap + indicator);
        if (actionWidth < metrics.minimumActionWidth() || rows <= 0) {
            return none();
        }
        int actionHeight = rows * row + (rows - 1) * gap;
        int height = 2 * pad + row + gap + actionHeight;
        int x = Math.clamp(anchorX, pad, viewportWidth - width - pad);
        int y = Math.clamp(anchorY, pad, viewportHeight - height - pad);
        var layout = new UiGridLayout(actionWidth, actionHeight, choices.size(), actionWidth, row, gap);
        return some(new UiDropdown<>(x, y, width, height, x + pad, y + pad, y + pad + row + gap,
                actionWidth, actionHeight, indicator, new UiActionGrid<>(choices, layout)));
    }

    /** Prefer directly below the trigger, then above, then a viewport-clamped overlay. */
    public static <A extends UiAction> Option<UiDropdown<A>> fitAnchored(List<A> choices, int viewportWidth,
            int viewportHeight, int anchorX, int triggerTop, int triggerBottom, int preferredWidth,
            UiMetrics metrics) {
        return fit(choices, viewportWidth, viewportHeight, anchorX, triggerBottom, preferredWidth, metrics)
                .map(popup -> {
                    int pad = metrics.panelPadding();
                    if ((long) triggerBottom + popup.height <= viewportHeight - pad
                            || (long) triggerTop - popup.height < pad) {
                        return popup;
                    }
                    int y = triggerTop - popup.height;
                    int dy = y - popup.y;
                    return new UiDropdown<>(popup.x, y, popup.width, popup.height, popup.contentX,
                            popup.contentY + dy, popup.actionY + dy, popup.actionWidth, popup.actionHeight,
                            popup.indicatorWidth, popup.input);
                });
    }

    public boolean contains(double px, double py) {
        return px >= x && px < (long) x + width && py >= y && py < (long) y + height;
    }

    public boolean scrollbar(double px, double py) {
        int left = x + width - (contentX - x) - indicatorWidth;
        return px >= left && px < left + indicatorWidth && py >= actionY && py < actionY + actionHeight;
    }

    public int relativeX(double px) {
        return (int) Math.floor(px - contentX);
    }

    public int relativeY(double py) {
        return (int) Math.floor(py - actionY);
    }
}
