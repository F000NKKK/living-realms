package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiDropdownTest {
    private record Choice(int id) implements UiAction {}

    @Test
    void boundedGeometryAndSharedCaptureFocusAndScrolling() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        var choices = new ArrayList<Choice>();
        for (int i = 0; i < 20; i++) {
            choices.add(new Choice(i));
        }
        assertTrue(UiDropdown.fit(choices, 100, 400, 0, 0, 200, metrics).isNone());
        assertTrue(UiDropdown.fit(choices, 400, 60, 0, 0, 200, metrics).isNone());
        assertTrue(UiDropdown.fit(List.<Choice>of(), 400, 400, 0, 0, 200, metrics).isNone());
        var popup = UiDropdown.fit(choices, 400, 400, 900, 900, 1000, metrics)
                .unwrapOrElse(() -> { throw new AssertionError(); });
        assertEquals(280, popup.width());
        assertEquals(400 - 8 - popup.width(), popup.x());
        assertEquals(400 - 8 - popup.height(), popup.y());
        assertEquals(6 * 20 + 5 * 4, popup.actionHeight());
        assertEquals(1, popup.input().layout().columns());
        assertEquals(20, popup.input().actions().size());
        choices.clear();
        assertEquals(20, popup.input().actions().size());
        assertTrue(popup.contains(popup.x(), popup.y()));
        assertFalse(popup.contains(popup.x() - 0.1, popup.y()));
        assertFalse(popup.contains(popup.x() + popup.width(), popup.y()));
        assertFalse(popup.contains(popup.x(), popup.y() - 0.1));
        assertFalse(popup.contains(popup.x(), popup.y() + popup.height()));
        int track = popup.x() + popup.width() - 8 - popup.indicatorWidth();
        assertTrue(popup.scrollbar(track, popup.actionY()));
        assertFalse(popup.scrollbar(track - 0.1, popup.actionY()));
        assertFalse(popup.scrollbar(track + popup.indicatorWidth(), popup.actionY()));
        assertFalse(popup.scrollbar(track, popup.actionY() - 0.1));
        assertFalse(popup.scrollbar(track, popup.actionY() + popup.actionHeight()));
        assertEquals(-1, popup.relativeX(popup.contentX() - 0.1));
        assertEquals(-1, popup.relativeY(popup.actionY() - 0.1));
        assertEquals(0, popup.relativeX(popup.contentX()));
        assertEquals(0, popup.relativeY(popup.actionY()));
        assertTrue(popup.input().press(0, 0));
        assertTrue(popup.input().release(0, 24).isNone());
        assertTrue(popup.input().press(0, 0));
        assertTrue(popup.input().release(0, 0).isSomeAnd(new Choice(0)::equals));
        popup.input().scrollBy(Integer.MAX_VALUE);
        assertEquals(popup.input().layout().maxScroll(), popup.input().scroll());
        assertTrue(popup.input().moveFocus(false));
        assertTrue(popup.input().activateFocus().isSomeAnd(new Choice(19)::equals));
        popup.input().setEnabled(false);
        assertTrue(popup.input().activateFocus().isNone());

        var small = UiDropdown.fit(List.of(new Choice(1)), 220, 100, -1, -1, 200, metrics)
                .unwrapOrElse(() -> { throw new AssertionError(); });
        assertEquals(8, small.x());
        assertEquals(8, small.y());
        assertEquals(20, small.actionHeight());
        assertEquals(200, small.width());
        assertEquals(1, small.input().actions().size());
    }

    @Test
    void viewportAndPreferredWidthLimitAndExactFit() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        assertEquals(136, UiDropdown.minimumWidth(metrics));
        var choices = List.of(new Choice(1), new Choice(2), new Choice(3));
        var exact = UiDropdown.fit(choices, 152, 76, 8, 8, 500, metrics)
                .unwrapOrElse(() -> { throw new AssertionError(); });
        assertEquals(136, exact.width());
        assertEquals(20, exact.actionHeight());
        assertEquals(60, exact.height());
        assertTrue(UiDropdown.fit(choices, 151, 76, 8, 8, 500, metrics).isNone());
        assertTrue(UiDropdown.fit(choices, 152, 75, 8, 8, 500, metrics).isNone());
    }
}
