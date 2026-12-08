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
    void exactGeometryForContentSizedMenuAndActionGrid() {
        var cache = new WandPanelLayout();
        var menu = cache.resolve(input(420, 260, 9, 220, 75, 2, 0, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(new WandPanelLayout.Panel(88, 80, 244, 100, 96, 88, 228, 20, 20, 84,
                2, 152, 0, 228, 0, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()), menu);
        var actions = cache.resolve(input(420, 260, 9, 290, 75, 2, 3, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(new WandPanelLayout.Panel(53, 56, 314, 148, 61, 64, 298, 20, 20, 132,
                2, 128, 44, 290, 4, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()), actions);
        var scroll = cache.resolve(input(420, 260, 9, 120, 75, 3, 8, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(new WandPanelLayout.Panel(88, 8, 244, 244, 96, 16, 228, 20, 20, 228,
                3, 100, 120, 220, 4, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()), scroll);
    }

    @Test
    void fourthSummaryRowFitsWithoutCoveringActionsOrFooter() {
        var cache = new WandPanelLayout();
        var menu = cache.resolve(input(420, 260, 9, 220, 75, 4, 2, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(4, menu.summaryRows());
        assertEquals(menu.contentY() + menu.headerHeight() + METRICS.gap() + 4 * menu.lineHeight(),
                menu.actionY());
        assertTrue(menu.actionY() + menu.actionHeight() <= menu.contentY() + menu.innerHeight() - menu.lineHeight());
        var shortMenu = cache.resolve(input(420, 110, 9, 220, 75, 4, 2, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertTrue(shortMenu.summaryRows() < 4);
        assertTrue(shortMenu.actionHeight() >= METRICS.actionHeight());
    }

    @Test
    void exactReaderAndConfirmationLayoutsKeepActionSpaceSeparate() {
        var cache = new WandPanelLayout();
        var details = cache.resolve(input(420, 260, 9, 120, 75, 5, 2, WandPanelLayout.Mode.DETAILS))
                .toOptional().orElseThrow();
        assertEquals(new WandPanelLayout.Panel(50, 26, 320, 208, 58, 34, 304, 13, 13, 192,
                4, 99, 0, 304, 0, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()), details);
        var confirmation = cache.resolve(input(420, 260, 9, 120, 75, 5, 2, WandPanelLayout.Mode.CONFIRMATION))
                .toOptional().orElseThrow();
        assertEquals(new WandPanelLayout.Panel(50, 26, 320, 208, 58, 34, 304, 13, 13, 192,
                10, 177, 32, 296, 4, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()), confirmation);
    }

    @Test
    void exactAdmissionBoundariesForHeaderContentAndActionRow() {
        var cache = new WandPanelLayout();
        assertTrue(cache.resolve(input(32, 260, 9, 120, 75, 0, 0, WandPanelLayout.Mode.MENU)).isNone());
        assertTrue(cache.resolve(input(33, 260, 9, 120, 75, 0, 0, WandPanelLayout.Mode.MENU)).isSome());
        assertTrue(cache.resolve(input(420, 75, 9, 120, 75, 0, 0, WandPanelLayout.Mode.MENU)).isNone());
        var header = cache.resolve(input(420, 76, 9, 120, 75, 0, 0, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(44, header.innerHeight());
        assertEquals(60, header.height());
        assertEquals(0, header.summaryRows());
        assertEquals(0, header.actionHeight());
        var before = cache.resolve(input(420, 99, 9, 120, 75, 3, 2, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(0, before.actionHeight());
        var first = cache.resolve(input(420, 100, 9, 120, 75, 3, 2, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(20, first.actionHeight());
        assertEquals(0, first.summaryRows());
        assertEquals(4, first.indicatorWidth());
        var narrow = cache.resolve(input(40, 260, 9, 120, 75, 0, 1, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(8, narrow.contentWidth());
        assertEquals(0, narrow.indicatorWidth());
        var wider = cache.resolve(input(41, 260, 9, 120, 75, 0, 1, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals(9, wider.contentWidth());
        assertEquals(4, wider.indicatorWidth());
        assertEquals(1, wider.actionWidth());
    }

    @Test
    void comfortableMenuMetricsAndSelectorGaps() {
        var metrics = WandPanelLayout.advancedMetrics(METRICS);
        assertEquals(148, metrics.minimumActionWidth());
        assertEquals(26, metrics.actionHeight());
        assertEquals(6, metrics.gap());
        assertEquals(10, metrics.panelPadding());
        assertEquals(METRICS.borderWidth(), metrics.borderWidth());
        assertEquals(METRICS.textPadding(), metrics.textPadding());
        var larger = new io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics(180, 34, 8, 14, 2, 6);
        assertEquals(larger, WandPanelLayout.advancedMetrics(larger));
        var panel = new WandPanelLayout().resolve(new WandPanelLayout.Input(600, 400, 9, 320, 75,
                4, 8, WandPanelLayout.Mode.MENU, metrics)).toOptional().orElseThrow();
        assertTrue(panel.width() >= 348);
        assertEquals(26, panel.lineHeight());
        assertEquals(26, panel.headerHeight());
        assertEquals(4, panel.summaryRows());
        int top = panel.contentY() + panel.headerHeight() + metrics.gap();
        int last = top + panel.lineHeight() - metrics.gap() - 1;
        assertTrue(panel.containsSelector(panel.contentX(), top, top, metrics.gap()));
        assertTrue(panel.containsSelector(panel.contentX(), last, top, metrics.gap()));
        assertFalse(panel.containsSelector(panel.contentX(), last + 1, top, metrics.gap()));
        assertFalse(panel.containsSelector(panel.contentX()-1, top, top, metrics.gap()));
        assertTrue(panel.actionHeight() >= metrics.actionHeight());
        assertTrue(panel.actionY()+panel.actionHeight() <= panel.contentY()+panel.innerHeight()-panel.lineHeight());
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
    void coordinateFormDocksOnlyWhenThereIsRoomAndBlocksWorldHitsThroughPadding() {
        var cache = new WandPanelLayout();
        var dock = cache.resolve(input(672, 260, 9, 120, 75, 0, 0, WandPanelLayout.Mode.FORM))
                .toOptional().orElseThrow();
        assertTrue(dock.form().isSome());
        assertEquals(8, dock.x());
        assertEquals(320, dock.width());
        assertTrue(dock.contains(dock.x(), dock.y()));
        assertTrue(dock.contains(dock.x() + dock.width() - 0.1, dock.y() + dock.height() - 0.1));
        assertFalse(dock.contains(dock.x() - 0.1, dock.y()));
        assertFalse(dock.contains(dock.x() + dock.width(), dock.y()));
        assertFalse(dock.contains(dock.x(), dock.y() - 0.1));
        assertFalse(dock.contains(dock.x(), dock.y() + dock.height()));
        assertFalse(dock.contains(336, 130));
        var narrow = cache.resolve(input(671, 260, 9, 120, 75, 0, 0, WandPanelLayout.Mode.FORM))
                .toOptional().orElseThrow();
        assertEquals((671 - 320) / 2, narrow.x());
        var small = cache.resolve(input(800, 100, 9, 120, 75, 0, 0, WandPanelLayout.Mode.FORM))
                .toOptional().orElseThrow();
        assertTrue(small.form().isNone());
        assertEquals(240, small.x());
        var menu = cache.resolve(input(800, 260, 9, 120, 75, 0, 0, WandPanelLayout.Mode.MENU))
                .toOptional().orElseThrow();
        assertEquals((800 - menu.width()) / 2, menu.x());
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
