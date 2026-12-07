package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiPeripheralHudLayoutTest {

    @Test
    void keepsCardsAtEdgesAndReservesSpaceAboveHotbar() {
        var layout = UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, 0);
        assertEquals(new UiPeripheralHudLayout.Card(10, 10, 200, 3), layout.settings());
        assertEquals(new UiPeripheralHudLayout.Card(432, 10, 158, 5), layout.context());
        assertEquals(new UiPeripheralHudLayout.Card(10, 74, 200, 8), layout.hints());
        assertEquals(314, layout.noticeY());
        assertEquals(52, UiPeripheralHudLayout.cardHeight(3, 12));
        assertTrue(layout.settings().visible());
    }

    @Test
    void shrinksAndClipsRowsInsteadOfDiscardingEntireCards() {
        var layout = UiPeripheralHudLayout.calculate(300, 180, 12, 3, 5, 8, 0);
        assertEquals(new UiPeripheralHudLayout.Card(10, 10, 95, 3), layout.settings());
        assertEquals(new UiPeripheralHudLayout.Card(216, 10, 74, 4), layout.context());
        assertFalse(layout.hints().visible());
        var noSettings = UiPeripheralHudLayout.calculate(300, 400, 12, 0, 0, 1, 0);
        assertFalse(noSettings.settings().visible());
        assertEquals(new UiPeripheralHudLayout.Card(10, 10, 95, 1), noSettings.hints());
    }

    @Test
    void suppressesCardsOnExtremelyNarrowOrShortViewports() {
        var narrow = UiPeripheralHudLayout.calculate(264, 400, 12, 3, 5, 8, 0);
        assertEquals(new UiPeripheralHudLayout.Card(0, 0, 0, 0), narrow.settings());
        assertEquals(narrow.settings(), narrow.context());
        assertEquals(narrow.settings(), narrow.hints());
        assertEquals(64, UiPeripheralHudLayout.calculate(265, 400, 12, 1, 1, 1, 0).context().width());
        var shortView = UiPeripheralHudLayout.calculate(600, 0, 12, 3, 5, 8, 0);
        assertFalse(shortView.settings().visible());
        assertFalse(shortView.context().visible());
        assertFalse(shortView.hints().visible());
        assertEquals(-86, shortView.noticeY());
    }

    @Test
    void checksInvalidInputsAndExactRowBoundary() {
        assertThrows(IllegalArgumentException.class, () -> UiPeripheralHudLayout.calculate(-1, 100, 1, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UiPeripheralHudLayout.calculate(100, -1, 1, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UiPeripheralHudLayout.calculate(100, 100, 0, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UiPeripheralHudLayout.calculate(100, 100, 1, -1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UiPeripheralHudLayout.calculate(100, 100, 1, 1, -1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UiPeripheralHudLayout.calculate(100, 100, 1, 1, 1, -1, 0));
        assertEquals(1, UiPeripheralHudLayout.calculate(300, 136, 12, 2, 0, 0, 0).settings().rows());
        assertEquals(0, UiPeripheralHudLayout.calculate(300, 135, 12, 2, 0, 0, 0).settings().rows());
    }

    @Test
    void alignsTopCardsUnlessRightSideHasAnObstacle() {
        var aligned = UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, 0);
        assertEquals(aligned.settings().y(), aligned.context().y());
        assertEquals(10, UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, 5).context().y());
        assertEquals(10, UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, 10).context().y());
        var reserved = UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, 108);
        assertEquals(108, reserved.context().y());
        assertEquals(aligned.settings(), reserved.settings());
        assertEquals(aligned.hints(), reserved.hints());
        assertFalse(UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, Integer.MAX_VALUE)
                .context().visible());
        assertThrows(IllegalArgumentException.class,
                () -> UiPeripheralHudLayout.calculate(600, 400, 12, 3, 5, 8, -1));
    }

    @Test
    void wideViewportMatchesOwnerRequestedProportionsAndCapsWidths() {
        var layout = UiPeripheralHudLayout.calculate(1000, 520, 12, 3, 5, 8, 0);
        assertEquals(new UiPeripheralHudLayout.Card(10, 10, 340, 3), layout.settings());
        assertEquals(new UiPeripheralHudLayout.Card(720, 10, 270, 5), layout.context());
        assertEquals(340, layout.hints().width());
        var large = UiPeripheralHudLayout.calculate(Integer.MAX_VALUE, 520, 12, 3, 5, 8, 0);
        assertEquals(340, large.settings().width());
        assertEquals(270, large.context().width());
        assertEquals(Integer.MAX_VALUE - 280, large.context().x());
    }

    @Test
    void geometryNeverIntersectsCentreOrNotificationAcrossViewportSizes() {
        for (int width = 0; width <= 1200; width += 17) {
            for (int height = 0; height <= 600; height += 13) {
                var layout = UiPeripheralHudLayout.calculate(width, height, 12, 3, 5, 8, 0);
                for (var card : java.util.List.of(layout.settings(), layout.context(), layout.hints())) {
                    if (card.visible()) {
                        assertTrue(card.x() >= 0);
                        assertTrue(card.x() + card.width() <= width);
                        assertTrue(card.y() + UiPeripheralHudLayout.cardHeight(card.rows(), 12)
                                + UiPeripheralHudLayout.SHADOW_OFFSET <= layout.noticeY() - UiPeripheralHudLayout.MARGIN);
                    }
                }
                if (layout.settings().visible() && layout.context().visible()) {
                    assertTrue(layout.settings().x() + layout.settings().width() <= (long) width * 35 / 100);
                    assertTrue(layout.context().x() >= (long) width * 72 / 100);
                    assertTrue(layout.settings().x() + layout.settings().width() < layout.context().x());
                }
            }
        }
    }
}
