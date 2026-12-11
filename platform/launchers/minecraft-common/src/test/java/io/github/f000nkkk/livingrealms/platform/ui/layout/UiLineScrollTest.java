package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiLineScrollTest {

    @Test
    void clampsNavigationAndKeepsPositionWhenTextReflows() {
        var scroll = new UiLineScroll();
        assertEquals(0, scroll.first());
        assertEquals(0, scroll.end());
        scroll.update(12, 4);
        assertEquals(4, scroll.end());
        scroll.scrollBy(3);
        assertEquals(3, scroll.first());
        assertEquals(7, scroll.end());
        scroll.update(12, 4);
        assertEquals(3, scroll.first());
        scroll.scrollBy(Integer.MAX_VALUE);
        assertEquals(8, scroll.first());
        assertEquals(12, scroll.end());
        scroll.update(12, 8);
        assertEquals(4, scroll.first());
        scroll.update(2, 8);
        assertEquals(0, scroll.first());
        assertEquals(2, scroll.end());
        scroll.scrollBy(Integer.MIN_VALUE);
        assertEquals(0, scroll.first());
    }

    @Test
    void acceptsEmptyAndZeroHeightViewportsWithoutOverflow() {
        var scroll = new UiLineScroll();
        scroll.update(Integer.MAX_VALUE, 0);
        scroll.scrollBy(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, scroll.first());
        assertEquals(Integer.MAX_VALUE, scroll.end());
        scroll.update(Integer.MAX_VALUE, 1);
        assertEquals(Integer.MAX_VALUE - 1, scroll.first());
        assertEquals(Integer.MAX_VALUE, scroll.end());
        scroll.scrollBy(Integer.MIN_VALUE);
        assertEquals(0, scroll.first());
        assertEquals(1, scroll.end());
        assertThrows(IllegalArgumentException.class, () -> scroll.update(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> scroll.update(0, -1));
    }
}
