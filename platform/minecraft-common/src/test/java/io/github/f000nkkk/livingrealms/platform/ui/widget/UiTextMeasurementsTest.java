package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UiTextMeasurementsTest {
    @Test
    void cachesExactPrefixWidthsAndSharesCenteredPointerGeometry() {
        var calls = new AtomicInteger();
        var m = new UiTextMeasurements(text -> {
            calls.incrementAndGet();
            return text.chars().map(ch -> ch == '-' ? 3 : ch == '1' ? 2 : 5).sum();
        });
        assertEquals("", m.text());
        assertEquals(0, m.width());
        assertEquals(0, m.nearest(100));
        m.update("-19");
        assertEquals("-19", m.text());
        assertEquals(3, calls.get());
        assertEquals(0, m.prefixWidth(0));
        assertEquals(3, m.prefixWidth(1));
        assertEquals(5, m.prefixWidth(2));
        assertEquals(10, m.prefixWidth(3));
        assertEquals(10, m.width());
        assertEquals(15, m.left(10, 20));
        assertEquals(0, m.nearest(1.49));
        assertEquals(1, m.nearest(1.5));
        assertEquals(2, m.nearest(4));
        assertEquals(3, m.nearest(7.5));
        for (int i = 0; i < 100; i++) {
            m.update(new String("-19"));
            assertEquals(2, m.nearest(5));
        }
        assertEquals(3, calls.get());
        m.update("1");
        assertEquals(2, m.width());
        assertEquals(1, m.nearest(20));
        assertEquals(4, calls.get());
        m.update("");
        assertEquals(0, m.width());
        assertEquals(0, m.nearest(-2));
        assertEquals(4, calls.get());
        m.update("9999");
        assertEquals(20, m.width());
        assertEquals(8, calls.get());
    }

    @Test
    void centeringWithOddAndNegativeAvailableSpaceMatchesPaint() {
        var m = new UiTextMeasurements(String::length);
        m.update("1234");
        assertEquals(12, m.left(10, 9));
        assertEquals(9, m.left(10, 2));
        assertEquals(0, m.nearest(-1));
        assertEquals(4, m.nearest(99));
        assertThrows(NullPointerException.class, () -> new UiTextMeasurements(null));
    }
}
