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
    void exactFitBelowTakesPrecedenceAndAboveKeepsHeaderAndActionAligned() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        var choices = List.of(new Choice(1), new Choice(2), new Choice(3));
        var exactBelow = UiDropdown.fitAnchored(choices, 400, 208, 50, 80, 92, 220, metrics)
                .toOptional().orElseThrow();
        assertEquals(108, exactBelow.height());
        assertEquals(92, exactBelow.y());
        assertEquals(58, exactBelow.contentX());
        assertEquals(100, exactBelow.contentY());
        assertEquals(124, exactBelow.actionY());

        var exactAbove = UiDropdown.fitAnchored(choices, 400, 240, 50, 116, 145, 220, metrics)
                .toOptional().orElseThrow();
        assertEquals(8, exactAbove.y());
        assertEquals(58, exactAbove.contentX());
        assertEquals(16, exactAbove.contentY());
        assertEquals(40, exactAbove.actionY());
        assertEquals(0, exactAbove.relativeY(40));
    }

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
        assertEquals(380, popup.width());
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
        assertEquals(0, small.indicatorWidth());
        assertEquals(184, small.actionWidth());
        assertFalse(small.scrollbar(small.contentX()+small.actionWidth()-1, small.actionY()));
    }

    @Test
    void anchoredMenuPrefersBelowThenAboveAndClampsWhenNeitherFits() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        var choices = List.of(new Choice(1), new Choice(2), new Choice(3));
        var below = UiDropdown.fitAnchored(choices,400,400,50,40,60,220,metrics).toOptional().orElseThrow();
        assertEquals(60,below.y());
        assertEquals(50,below.x());
        assertEquals(0,below.indicatorWidth());
        assertEquals(204,below.actionWidth());
        var above = UiDropdown.fitAnchored(choices,400,400,50,300,320,220,metrics).toOptional().orElseThrow();
        assertEquals(300-above.height(),above.y());
        assertEquals(below.actionY()-below.y(),above.actionY()-above.y());
        assertTrue(above.contains(above.contentX(),above.actionY()));
        assertTrue(above.input().press(above.relativeX(above.contentX()),above.relativeY(above.actionY())));
        assertTrue(above.input().release(0,0).isSomeAnd(new Choice(1)::equals));
        var clamped = UiDropdown.fitAnchored(choices,400,170,50,60,80,220,metrics).toOptional().orElseThrow();
        assertEquals(170-8-clamped.height(),clamped.y());
        assertTrue(UiDropdown.fitAnchored(choices,50,50,0,0,10,220,metrics).isNone());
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
