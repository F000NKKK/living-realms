package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class WandPanelLayoutTest {
    private static final io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics METRICS =
            RealmUiThemes.DEFAULT.metrics();

    private static WandPanelLayout.Input input(int w, int h, int font, int text, int fields,
            int summaries, int actions, WandPanelLayout.Mode mode) {
        return new WandPanelLayout.Input(w, h, font, text, fields, summaries, actions, mode, METRICS);
    }

    @Test
    void cachesBothValidAndUnavailableLayoutsByEveryInput() {
        var cache = new WandPanelLayout();
        var initial = input(420, 260, 9, 120, 75, 3, 0, WandPanelLayout.Mode.FORM);
        var first = cache.resolve(initial);
        var panel = first.toOptional().orElseThrow();
        assertSame(first, cache.resolve(input(420, 260, 9, 120, 75, 3, 0, WandPanelLayout.Mode.FORM)));
        assertSame(panel.form(), cache.resolve(initial).toOptional().orElseThrow().form());
        assertTrue(panel.form().isSome());
        var resized = cache.resolve(input(420, 100, 9, 120, 75, 3, 0, WandPanelLayout.Mode.FORM));
        assertNotSame(first, resized);
        assertTrue(resized.toOptional().orElseThrow().form().isNone());
        var tooSmall = input(420, 30, 9, 120, 75, 3, 0, WandPanelLayout.Mode.FORM);
        var absent = cache.resolve(tooSmall);
        assertTrue(absent.isNone());
        assertSame(absent, cache.resolve(tooSmall));
        assertNotSame(first, cache.resolve(initial));
        var details = cache.resolve(input(420, 260, 9, 120, 75, 3, 0, WandPanelLayout.Mode.DETAILS));
        assertTrue(details.toOptional().orElseThrow().form().isNone());
    }

    @Test
    void actionAndHeaderHitsUseDisjointHalfOpenBounds() {
        var p = new WandPanelLayout().resolve(input(420, 260, 9, 120, 75, 3, 8,
                WandPanelLayout.Mode.MENU)).toOptional().orElseThrow();
        int x = p.contentX(), y = p.contentY(), ay = p.actionY();
        assertTrue(p.containsHeader(x, y));
        assertFalse(p.containsHeader(x-1, y));
        assertFalse(p.containsHeader(x+p.contentWidth(), y));
        assertFalse(p.containsHeader(x, y-1));
        assertFalse(p.containsHeader(x, y+p.headerHeight()));
        assertTrue(p.containsLine(x, y, y));
        assertFalse(p.containsLine(x-1, y, y));
        assertFalse(p.containsLine(x+p.contentWidth(), y, y));
        assertFalse(p.containsLine(x, y-1, y));
        assertFalse(p.containsLine(x, y+p.lineHeight(), y));
        assertTrue(p.containsAction(x, ay));
        assertFalse(p.containsAction(x-1, ay));
        assertFalse(p.containsAction(x+p.actionWidth(), ay));
        assertFalse(p.containsAction(x, ay-1));
        assertFalse(p.containsAction(x, ay+p.actionHeight()));
        int track = x+p.contentWidth()-p.indicatorWidth();
        assertTrue(p.containsScrollbar(track, ay));
        assertFalse(p.containsScrollbar(track-1, ay));
        assertFalse(p.containsScrollbar(x+p.contentWidth(), ay));
        assertFalse(p.containsScrollbar(track, ay-1));
        assertFalse(p.containsScrollbar(track, ay+p.actionHeight()));
        assertEquals(-1, p.relativeX(x-0.1));
        assertEquals(2, p.relativeY(ay+2.9));
    }

    @Test
    void smallMenusNeverExposeClippedFirstRowAndAllModesStayInsideViewport() {
        var cache = new WandPanelLayout();
        assertTrue(cache.resolve(input(420, 65, 9, 120, 75, 3, 2, WandPanelLayout.Mode.MENU)).isNone());
        var shortMenu = cache.resolve(input(420, 80, 9, 120, 75, 3, 2, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(0, shortMenu.actionHeight());
        assertEquals(0, shortMenu.indicatorWidth());
        assertEquals(shortMenu.contentWidth(), shortMenu.actionWidth());
        var compact = cache.resolve(input(420, 260, 9, 120, 75, 1, 0, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(184, compact.width());
        assertEquals(0, compact.actionHeight());
        for (var mode : WandPanelLayout.Mode.values()) {
            for (int w : new int[]{20, 36, 40, 100, 240, 420}) {
                for (int h : new int[]{30, 65, 80, 110, 150, 260}) {
                    for (int count : new int[]{0, 1, 8}) {
                        for (int font : new int[]{9, 16}) {
                            var result = cache.resolve(input(w,h,font,330,75,5,count,mode));
                            result.inspect(p -> {
                                assertTrue(p.x() >= 0 && p.y() >= 0);
                                assertTrue(p.x()+p.width() <= w && p.y()+p.height() <= h);
                                assertTrue(p.contentWidth() > 0);
                                assertTrue(p.innerHeight() >= 2*p.lineHeight());
                                assertTrue(p.actionHeight() == 0 || p.actionHeight() >= METRICS.actionHeight());
                                if (p.actionHeight() > 0) {
                                    assertTrue(p.actionY()+p.actionHeight() <= p.contentY()+p.innerHeight()-p.lineHeight());
                                }
                                p.form().inspect(form -> assertTrue(form.height() <= p.innerHeight()));
                            });
                        }
                    }
                }
            }
        }
    }
}
