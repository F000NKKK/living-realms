package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonState;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiActionGridTest {

    private enum Action implements UiAction { BUY, SELL, INSPECT }

    private static UiActionGrid<Action> grid() {
        return new UiActionGrid<>(List.of(Action.BUY, Action.SELL, Action.INSPECT),
                new UiGridLayout(22, 10, 3, 10, 10, 2));
    }

    @Test
    void pointerCaptureRequiresSameCellAndReleaseOnlyOnce() {
        var grid = grid();
        assertEquals(List.of(Action.BUY, Action.SELL, Action.INSPECT), grid.actions());
        assertEquals(3, grid.layout().itemCount());
        assertEquals(UiButtonState.NORMAL, grid.visualState(0));
        grid.movePointer(0, 0);
        assertEquals(UiButtonState.HOVERED, grid.visualState(0));
        assertTrue(grid.press(0, 0));
        assertEquals(UiButtonState.PRESSED, grid.visualState(0));
        grid.movePointer(12, 0);
        assertEquals(UiButtonState.FOCUSED, grid.visualState(0));
        assertEquals(UiButtonState.HOVERED, grid.visualState(1));
        assertEquals(none(), grid.release(12, 0));
        assertEquals(none(), grid.release(0, 0));
        assertFalse(grid.press(10, 0));
        assertEquals(none(), grid.release(10, 0));
        assertTrue(grid.press(12, 0));
        assertEquals(some(Action.SELL), grid.release(12, 0));
        assertEquals(none(), grid.release(12, 0));
        assertEquals(UiButtonState.HOVERED, grid.visualState(1));
        assertThrows(IndexOutOfBoundsException.class, () -> grid.visualState(3));
    }

    @Test
    void keyboardWrapsAndRevealsFocusedRows() {
        var grid = grid();
        assertEquals(none(), grid.activateFocus());
        assertTrue(grid.moveFocus(true));
        assertEquals(some(Action.BUY), grid.activateFocus());
        assertTrue(grid.moveFocus(true));
        assertEquals(some(Action.SELL), grid.activateFocus());
        assertTrue(grid.moveFocus(true));
        assertEquals(12, grid.scroll());
        assertEquals(some(Action.INSPECT), grid.activateFocus());
        assertTrue(grid.moveFocus(true));
        assertEquals(0, grid.scroll());
        assertEquals(some(Action.BUY), grid.activateFocus());
        assertTrue(grid.moveFocus(false));
        assertEquals(12, grid.scroll());
        assertEquals(some(Action.INSPECT), grid.activateFocus());
        assertTrue(grid.moveFocus(false));
        assertEquals(0, grid.scroll());
        assertEquals(some(Action.SELL), grid.activateFocus());

        var backwards = grid();
        assertTrue(backwards.moveFocus(false));
        assertEquals(some(Action.INSPECT), backwards.activateFocus());
    }

    @Test
    void disablingScrollingAndKeyboardCancelPointerCapture() {
        var grid = grid();
        assertTrue(grid.press(0, 0));
        grid.setEnabled(false);
        assertEquals(UiButtonState.DISABLED, grid.visualState(0));
        assertFalse(grid.press(0, 0));
        assertFalse(grid.moveFocus(true));
        assertEquals(none(), grid.activateFocus());
        grid.setEnabled(true);
        assertEquals(UiButtonState.FOCUSED, grid.visualState(0));
        assertEquals(none(), grid.release(0, 0));
        assertTrue(grid.press(0, 0));
        grid.scrollBy(Integer.MAX_VALUE);
        assertEquals(12, grid.scroll());
        assertEquals(none(), grid.release(0, 0));
        assertTrue(grid.press(0, 0));
        assertEquals(some(Action.INSPECT), grid.release(0, 0));
        grid.scrollBy(Integer.MIN_VALUE);
        assertEquals(0, grid.scroll());
        assertTrue(grid.press(0, 0));
        assertTrue(grid.moveFocus(true));
        assertEquals(none(), grid.release(0, 0));
    }

    @Test
    void scrollbarThumbAndTrackCaptureNeverActivateContent() {
        var grid = new UiActionGrid<>(List.of(Action.BUY, Action.SELL, Action.INSPECT),
                new UiGridLayout(10, 20, 3, 10, 20, 0));
        assertTrue(grid.press(0, 0));
        assertTrue(grid.pressScrollbar(3));
        assertEquals(0, grid.scroll());
        grid.movePointer(0, 0);
        assertEquals(UiButtonState.FOCUSED, grid.visualState(0));
        assertEquals(none(), grid.release(0, 0));
        assertTrue(grid.dragScrollbar(9));
        assertEquals(20, grid.scroll());
        assertTrue(grid.dragScrollbar(Integer.MAX_VALUE));
        assertEquals(40, grid.scroll());
        assertTrue(grid.dragScrollbar(Integer.MIN_VALUE));
        assertEquals(0, grid.scroll());
        assertTrue(grid.releaseScrollbar());
        assertFalse(grid.releaseScrollbar());
        assertFalse(grid.dragScrollbar(10));

        assertTrue(grid.pressScrollbar(19));
        assertEquals(40, grid.scroll());
        assertTrue(grid.dragScrollbar(4));
        assertEquals(0, grid.scroll());
        assertTrue(grid.releaseScrollbar());
    }

    @Test
    void trackAboveThumbAndExactThumbEdgesRespectCaptureGeometry() {
        var grid = new UiActionGrid<>(List.of(Action.BUY, Action.SELL, Action.INSPECT),
                new UiGridLayout(10, 20, 3, 10, 20, 0));
        grid.scrollBy(40);
        // At the bottom the thumb occupies [12, 20). A click above it is a track click.
        assertTrue(grid.pressScrollbar(0));
        assertEquals(0, grid.scroll());
        assertTrue(grid.releaseScrollbar());

        // The bottom edge of the top thumb is outside its half-open interval.
        assertTrue(grid.pressScrollbar(8));
        assertEquals(13, grid.scroll());
        assertTrue(grid.releaseScrollbar());

        grid.scrollBy(40);
        assertTrue(grid.pressScrollbar(12));
        assertEquals(40, grid.scroll());
        assertTrue(grid.dragScrollbar(6));
        assertEquals(20, grid.scroll());
        assertTrue(grid.releaseScrollbar());

        // A second press replaces the prior capture without preserving an obsolete offset.
        grid.scrollBy(40);
        assertTrue(grid.pressScrollbar(19));
        assertTrue(grid.pressScrollbar(0));
        assertEquals(0, grid.scroll());
        assertTrue(grid.dragScrollbar(10));
        assertEquals(20, grid.scroll());
        assertTrue(grid.releaseScrollbar());
        assertEquals(none(), grid.release(0, 0));
    }

    @Test
    void rejectsUnusableTracksAndCancelsCaptureOnOtherInput() {
        var grid = new UiActionGrid<>(List.of(Action.BUY, Action.SELL, Action.INSPECT),
                new UiGridLayout(10, 20, 3, 10, 20, 0));
        assertFalse(grid.pressScrollbar(-1));
        assertFalse(grid.pressScrollbar(20));
        grid.setEnabled(false);
        assertFalse(grid.pressScrollbar(0));
        grid.setEnabled(true);
        assertTrue(grid.pressScrollbar(0));
        grid.setEnabled(false);
        assertFalse(grid.dragScrollbar(19));
        grid.setEnabled(true);
        assertTrue(grid.pressScrollbar(0));
        grid.scrollBy(5);
        assertFalse(grid.releaseScrollbar());
        assertTrue(grid.pressScrollbar(2));
        assertTrue(grid.moveFocus(true));
        assertFalse(grid.dragScrollbar(19));
        assertTrue(grid.pressScrollbar(0));
        assertTrue(grid.press(0, 0));
        assertFalse(grid.releaseScrollbar());
        assertEquals(some(Action.BUY), grid.release(0, 0));

        var fitting = new UiActionGrid<>(List.of(Action.BUY), new UiGridLayout(10, 20, 1, 10, 20, 0));
        assertFalse(fitting.pressScrollbar(0));
        var tiny = new UiActionGrid<>(List.of(Action.BUY, Action.SELL),
                new UiGridLayout(10, 5, 2, 10, 20, 0));
        assertFalse(tiny.pressScrollbar(0));
    }

    @Test
    void validatesProjectionAndHandlesEmptyOrInvisibleViewports() {
        var empty = new UiActionGrid<Action>(List.of(), new UiGridLayout(10, 10, 0, 10, 10, 0));
        assertFalse(empty.moveFocus(true));
        assertFalse(empty.press(0, 0));
        var hidden = new UiActionGrid<>(List.of(Action.BUY), new UiGridLayout(10, 0, 1, 10, 10, 0));
        assertFalse(hidden.moveFocus(true));
        assertFalse(hidden.press(0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new UiActionGrid<>(List.of(Action.BUY), new UiGridLayout(10, 10, 0, 10, 10, 0)));
        assertThrows(NullPointerException.class, () -> new UiActionGrid<Action>(null,
                new UiGridLayout(10, 10, 0, 10, 10, 0)));
        assertThrows(NullPointerException.class, () -> new UiActionGrid<>(List.of(Action.BUY), null));

        var actions = new ArrayList<>(List.of(Action.BUY));
        var one = new UiActionGrid<>(actions, new UiGridLayout(10, 5, 1, 10, 10, 0));
        actions.clear();
        assertTrue(one.moveFocus(true));
        assertEquals(5, one.scroll());
        assertEquals(some(Action.BUY), one.activateFocus());
        assertTrue(one.moveFocus(true));
        assertEquals(0, one.scroll());
        assertEquals(some(Action.BUY), one.activateFocus());
    }
}
