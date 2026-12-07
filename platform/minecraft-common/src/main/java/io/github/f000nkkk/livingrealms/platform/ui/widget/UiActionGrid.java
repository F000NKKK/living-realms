package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiScrollThumb;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonState;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Client-thread input state for one immutable action projection; never executes game actions. */
public final class UiActionGrid<A extends UiAction> {

    private static final int NO_ITEM = -1;

    private final List<A> actions;
    private final UiGridLayout layout;
    private int scroll;
    private int hovered = NO_ITEM;
    private int focused = NO_ITEM;
    private int pressed = NO_ITEM;
    private boolean enabled = true;
    private int scrollbarGrab = NO_ITEM;
    private int scrollbarTravel;

    public UiActionGrid(List<A> actions, UiGridLayout layout) {
        this.actions = List.copyOf(actions);
        this.layout = requireNonNull(layout);
        if (this.actions.size() != layout.itemCount()) {
            throw new IllegalArgumentException("Action count differs from grid layout");
        }
    }

    public List<A> actions() {
        return actions;
    }

    public UiGridLayout layout() {
        return layout;
    }

    public int scroll() {
        return scroll;
    }

    /** Coordinates are viewport-relative GUI pixels. */
    public void movePointer(int x, int y) {
        hovered = enabled && scrollbarGrab == NO_ITEM ? layout.hit(x, y, scroll) : NO_ITEM;
    }

    /** Capture only a primary-button press; caller maps physical input to this operation. */
    public boolean press(int x, int y) {
        releaseScrollbar();
        movePointer(x, y);
        pressed = hovered;
        if (pressed == NO_ITEM) {
            return false;
        }
        focused = pressed;
        return true;
    }

    /** Release activates only the original captured cell, once. */
    public Option<A> release(int x, int y) {
        movePointer(x, y);
        int captured = pressed;
        pressed = NO_ITEM;
        return captured != NO_ITEM && captured == hovered ? some(actions.get(captured)) : none();
    }

    /** Wrap keyboard traversal and reveal the focused row without leaving the viewport. */
    public boolean moveFocus(boolean forward) {
        if (!enabled || actions.isEmpty() || layout.viewportHeight() == 0) {
            return false;
        }
        int step = forward ? 1 : -1;
        focused = focused == NO_ITEM ? (forward ? 0 : actions.size() - 1)
                : Math.floorMod(focused + step, actions.size());
        pressed = NO_ITEM;
        releaseScrollbar();
        var cell = layout.cell(focused, scroll);
        if (cell.y() < 0) {
            scroll = layout.clampScroll(scroll + cell.y());
        } else if ((long) cell.y() + cell.height() > layout.viewportHeight()) {
            long adjustment = (long) cell.y() + cell.height() - layout.viewportHeight();
            scroll = (int) Math.min(layout.maxScroll(), scroll + adjustment);
        }
        hovered = NO_ITEM;
        return true;
    }

    public Option<A> activateFocus() {
        return enabled && focused != NO_ITEM ? some(actions.get(focused)) : none();
    }

    /**
     * Capture a scrollbar press after the caller has checked its horizontal track bounds.
     * Clicking the thumb preserves its grab offset; clicking the track centers it at the pointer.
     */
    public boolean pressScrollbar(int y) {
        releaseScrollbar();
        hovered = NO_ITEM;
        pressed = NO_ITEM;
        if (!enabled || y < 0 || y >= layout.viewportHeight()) {
            return false;
        }
        return UiScrollThumb.calculate(layout.viewportHeight(), layout.contentHeight(), scroll,
                UiScrollThumb.MINIMUM_HEIGHT).isSomeAnd(thumb -> {
                    scrollbarTravel = layout.viewportHeight() - thumb.height();
                    if (scrollbarTravel == 0) {
                        return false;
                    }
                    if (y >= thumb.offset() && y < thumb.offset() + thumb.height()) {
                        scrollbarGrab = y - thumb.offset();
                    } else {
                        scrollbarGrab = thumb.height() / 2;
                        dragScrollbar(y);
                    }
                    return true;
                });
    }

    /** Continue a captured drag outside the track, clamping to its endpoints. */
    public boolean dragScrollbar(int y) {
        if (scrollbarGrab == NO_ITEM) {
            return false;
        }
        long top = Math.clamp((long) y - scrollbarGrab, 0L, (long) scrollbarTravel);
        scroll = (int) ((top * layout.maxScroll() + scrollbarTravel / 2L) / scrollbarTravel);
        return true;
    }

    /** Consume release only when the scrollbar owned the pointer. */
    public boolean releaseScrollbar() {
        boolean captured = scrollbarGrab != NO_ITEM;
        scrollbarGrab = NO_ITEM;
        return captured;
    }

    /** Scrolling cancels pointer capture so a different row cannot receive the old press. */
    public void scrollBy(int pixels) {
        releaseScrollbar();
        scroll = (int) Math.clamp((long) scroll + pixels, 0L, (long) layout.maxScroll());
        hovered = NO_ITEM;
        pressed = NO_ITEM;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) {
            releaseScrollbar();
            hovered = NO_ITEM;
            pressed = NO_ITEM;
        }
    }

    public UiButtonState visualState(int index) {
        actions.get(index); // Enforce the action index contract even when disabled.
        if (!enabled) {
            return UiButtonState.DISABLED;
        }
        if (index == pressed && index == hovered) {
            return UiButtonState.PRESSED;
        }
        if (index == hovered) {
            return UiButtonState.HOVERED;
        }
        if (index == focused) {
            return UiButtonState.FOCUSED;
        }
        return UiButtonState.NORMAL;
    }
}
