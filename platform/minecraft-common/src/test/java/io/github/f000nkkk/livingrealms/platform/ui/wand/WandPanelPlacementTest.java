package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static org.junit.jupiter.api.Assertions.*;

final class WandPanelPlacementTest {
    private static final int WIDTH = 800;
    private static final int HEIGHT = 400;
    private final WandPanelLayout layout = new WandPanelLayout();

    private io.github.f000nkkk.livingrealms.foundation.types.Option<WandPanelLayout.Panel> panel(
            int width, int height, WandPanelLayout.Mode mode) {
        return layout.resolve(new WandPanelLayout.Input(width, height, 9, 100, 75, 0, 0,
                mode, RealmUiThemes.DEFAULT.metrics()));
    }

    @Test
    void translatedPanelKeepsExactContentAndHitGeometryAndCachesUnchangedPosition() {
        var placement = new WandPanelPlacement();
        var base = panel(WIDTH, HEIGHT, WandPanelLayout.Mode.FORM);
        var original = base.toOptional().orElseThrow();
        assertSame(base, placement.resolve(base, WIDTH, HEIGHT));
        assertFalse(placement.dragging());
        assertFalse(placement.move(0, 0, WIDTH, HEIGHT));
        assertFalse(placement.end(true));
        double x = original.contentX() + 2;
        double y = original.contentY() + 3;
        assertTrue(WandPanelPlacement.titleAt(original, x, y));
        assertFalse(WandPanelPlacement.titleAt(original, original.x(), original.y()));
        assertFalse(WandPanelPlacement.titleAt(original, Double.NaN, y));
        assertFalse(placement.begin(original, original.x(), original.y()));
        assertTrue(placement.begin(original, x, y));
        assertTrue(placement.dragging());
        assertFalse(placement.begin(original, x, y));
        assertTrue(placement.move(x + 100, y + 20, WIDTH, HEIGHT));
        var moved = placement.resolve(base, WIDTH, HEIGHT);
        var p = moved.toOptional().orElseThrow();
        assertEquals(original.x() + 100, p.x());
        assertEquals(original.y() + 20, p.y());
        assertEquals(original.contentX() + 100, p.contentX());
        assertEquals(original.contentY() + 20, p.contentY());
        assertEquals(original.actionY() + 20, p.actionY());
        assertEquals(original.width(), p.width());
        assertEquals(original.height(), p.height());
        assertEquals(original.contentWidth(), p.contentWidth());
        assertEquals(original.lineHeight(), p.lineHeight());
        assertEquals(original.headerHeight(), p.headerHeight());
        assertEquals(original.innerHeight(), p.innerHeight());
        assertEquals(original.summaryRows(), p.summaryRows());
        assertEquals(original.actionWidth(), p.actionWidth());
        assertEquals(original.actionHeight(), p.actionHeight());
        assertEquals(original.indicatorWidth(), p.indicatorWidth());
        assertSame(original.form(), p.form());
        assertTrue(WandPanelPlacement.titleAt(p, x + 100, y + 20));
        assertFalse(p.contains(original.x(), original.y()));
        assertTrue(placement.move(x + 100.1, y + 20.1, WIDTH, HEIGHT));
        assertSame(moved, placement.resolve(base, WIDTH, HEIGHT));
        assertFalse(placement.move(Double.NaN, 0, WIDTH, HEIGHT));
        assertFalse(placement.move(0, Double.POSITIVE_INFINITY, WIDTH, HEIGHT));
        assertFalse(placement.move(0, 0, original.width() - 1, HEIGHT));
        assertFalse(placement.move(0, 0, WIDTH, original.height() - 1));
        assertSame(moved, placement.resolve(base, WIDTH, HEIGHT));
        assertTrue(placement.end(true));
        assertFalse(placement.dragging());
        assertSame(moved, placement.resolve(base, WIDTH, HEIGHT));
        assertTrue(placement.begin(p, p.contentX(), p.contentY()));
        assertTrue(placement.move(-100, -100, WIDTH, HEIGHT));
        var corner = placement.resolve(base, WIDTH, HEIGHT).toOptional().orElseThrow();
        assertEquals(0, corner.x());
        assertEquals(0, corner.y());
        assertTrue(placement.end(false));
        assertEquals(p, placement.resolve(base, WIDTH, HEIGHT).toOptional().orElseThrow());
        placement.reset();
        assertSame(base, placement.resolve(base, WIDTH, HEIGHT));
    }

    @Test
    void verticalOnlyMovementInvalidatesCacheEvenWhenXIsUnchanged() {
        var placement = new WandPanelPlacement();
        var base = panel(WIDTH, HEIGHT, WandPanelLayout.Mode.FORM);
        var original = base.toOptional().orElseThrow();
        double x = original.contentX(), y = original.contentY();
        assertTrue(placement.begin(original, x, y));
        assertTrue(placement.move(x, y+10, WIDTH, HEIGHT));
        var first = placement.resolve(base, WIDTH, HEIGHT);
        assertEquals(original.x(), first.toOptional().orElseThrow().x());
        assertEquals(original.y()+10, first.toOptional().orElseThrow().y());
        assertTrue(placement.move(x, y+20, WIDTH, HEIGHT));
        var second = placement.resolve(base, WIDTH, HEIGHT);
        assertNotSame(first, second);
        assertEquals(original.x(), second.toOptional().orElseThrow().x());
        assertEquals(original.y()+20, second.toOptional().orElseThrow().y());
        assertSame(second, placement.resolve(base, WIDTH, HEIGHT));
        assertTrue(placement.end(false));
        assertSame(base, placement.resolve(base, WIDTH, HEIGHT));
    }

    @Test
    void clampsBothEdgesAndResizeWithoutMovingOtherModesOrLosingPreferredPosition() {
        var placement = new WandPanelPlacement();
        var base = panel(WIDTH, HEIGHT, WandPanelLayout.Mode.FORM);
        var original = base.toOptional().orElseThrow();
        assertTrue(placement.begin(original, original.contentX(), original.contentY()));
        assertTrue(placement.move(original.contentX(), original.contentY(), WIDTH, HEIGHT));
        assertSame(base, placement.resolve(base, WIDTH, HEIGHT));
        assertTrue(placement.move(Double.MAX_VALUE, Double.MAX_VALUE, WIDTH, HEIGHT));
        var edge = placement.resolve(base, WIDTH, HEIGHT).toOptional().orElseThrow();
        assertEquals(WIDTH - edge.width(), edge.x());
        assertEquals(HEIGHT - edge.height(), edge.y());
        assertTrue(placement.end(true));
        var small = panel(420, 260, WandPanelLayout.Mode.FORM);
        var shrunk = placement.resolve(small, 420, 260).toOptional().orElseThrow();
        assertEquals(420 - shrunk.width(), shrunk.x());
        assertEquals(260 - shrunk.height(), shrunk.y());
        assertEquals(edge, placement.resolve(base, WIDTH, HEIGHT).toOptional().orElseThrow());
        var menu = panel(WIDTH, HEIGHT, WandPanelLayout.Mode.MENU);
        assertSame(menu, placement.resolve(menu, WIDTH, HEIGHT));
        assertFalse(WandPanelPlacement.titleAt(menu.toOptional().orElseThrow(), 0, 0));
        assertTrue(placement.resolve(none(), WIDTH, HEIGHT).isNone());
        assertTrue(placement.begin(edge, edge.contentX(), edge.contentY()));
        placement.reset();
        assertFalse(placement.dragging());
        assertSame(base, placement.resolve(base, WIDTH, HEIGHT));
    }
}
