package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.ArrayList;
import java.util.List;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateLayoutTest {
    private static final UiMetrics METRICS = RealmUiThemes.DEFAULT.metrics();

    @Test
    void allVisibleElementsHaveRealGapsAndShareExactHitBounds() {
        var layout = WandCoordinateLayout.fit(304, 220, 9, 75, METRICS).toOptional().orElseThrow();
        assertEquals(149, layout.height());
        assertEquals(20, layout.field(0).height());
        assertEquals(4, layout.field(0).y() - layout.label(0).y() - layout.label(0).height());
        assertEquals(8, layout.label(3).y() - layout.field(0).y() - layout.field(0).height());
        assertEquals(8, layout.status().y() - layout.field(3).y() - layout.field(3).height());
        assertEquals(304, layout.field(2).x() + layout.field(2).width());
        assertEquals(304, layout.button(1).x() + layout.button(1).width());
        assertGeometry(layout, 304, 220);
    }

    @Test
    void adaptsToFontAndViewportWithoutOverlappingOrPublishingHiddenControls() {
        for (int font : new int[]{8, 9, 12, 16, 20}) {
            for (int width = 64; width <= 360; width += 7) {
                for (int height = 50; height <= 260; height += 9) {
                    int minimum = 5 * font + 10;
                    var result = WandCoordinateLayout.fit(width, height, font, minimum, METRICS);
                    if (result.isSome()) {
                        assertGeometry(result.toOptional().orElseThrow(), width, height);
                    }
                }
            }
        }
        var compact = WandCoordinateLayout.fit(304, 125, 9, 75, METRICS).toOptional().orElseThrow();
        assertEquals(13, compact.field(0).height());
        assertGeometry(compact, 304, 125);
        assertTrue(WandCoordinateLayout.fit(228, 125, 9, 75, METRICS).isNone());
        assertTrue(WandCoordinateLayout.fit(229, 125, 9, 75, METRICS).isSome());
        assertTrue(WandCoordinateLayout.fit(304, 30, 9, 75, METRICS).isNone());
        var tightMetrics = new UiMetrics(112, 12, 0, 8, 1, 4);
        assertGeometry(WandCoordinateLayout.fit(304, 220, 9, 0, tightMetrics)
                .toOptional().orElseThrow(), 304, 220);
        assertEquals(24, WandCoordinateLayout.fit(304, 300, 16, 75, METRICS)
                .toOptional().orElseThrow().field(0).height());
    }

    @Test
    void normalAndCompactHeightBoundariesAreInclusive() {
        assertEquals(20, WandCoordinateLayout.fit(304, 149, 9, 75, METRICS)
                .toOptional().orElseThrow().field(0).height());
        assertEquals(13, WandCoordinateLayout.fit(304, 148, 9, 75, METRICS)
                .toOptional().orElseThrow().field(0).height());
        var compact = WandCoordinateLayout.fit(304, 106, 9, 75, METRICS).toOptional().orElseThrow();
        assertEquals(106, compact.height());
        assertTrue(WandCoordinateLayout.fit(304, 105, 9, 75, METRICS).isNone());
    }

    @Test
    void wheelHitTestingRejectsLabelsGapsAndExclusiveEdges() {
        var layout = WandCoordinateLayout.fit(304, 220, 9, 75, METRICS).toOptional().orElseThrow();
        for (int i = 0; i < WandCoordinateEditor.FIELDS; i++) {
            var field = layout.field(i);
            assertEquals(i, layout.fieldAt(field.x(), field.y()).toOptional().orElseThrow());
            assertEquals(i, layout.fieldAt(field.x() + field.width() - 0.01,
                    field.y() + field.height() - 0.01).toOptional().orElseThrow());
            assertTrue(layout.fieldAt(field.x()+field.width(), field.y()).isNone());
            assertTrue(layout.fieldAt(field.x(), field.y()+field.height()).isNone());
            assertTrue(layout.fieldAt(layout.label(i).x(), layout.label(i).y()).isNone());
        }
        assertTrue(layout.fieldAt(layout.hint().x(), layout.hint().y()).isNone());
        assertTrue(layout.fieldAt(layout.button(0).x(), layout.button(0).y()).isNone());
        assertTrue(layout.fieldAt(Double.NaN, 0).isNone());
        assertTrue(layout.fieldAt(-1, -1).isNone());
    }

    private static void assertGeometry(WandCoordinateLayout layout, int width, int height) {
        assertTrue(layout.height() <= height);
        var rectangles = new ArrayList<>(List.of(layout.title(), layout.status(), layout.hint(),
                layout.button(0), layout.button(1)));
        for (int i = 0; i < WandCoordinateEditor.FIELDS; i++) {
            rectangles.add(layout.label(i));
            rectangles.add(layout.field(i));
        }
        for (int i = 0; i < rectangles.size(); i++) {
            var a = rectangles.get(i);
            assertTrue(a.x() >= 0 && a.y() >= 0);
            assertTrue(a.width() > 0 && a.height() > 0);
            assertTrue(a.x() + a.width() <= width && a.y() + a.height() <= height);
            assertTrue(a.contains(a.x(), a.y()));
            assertFalse(a.contains(a.x() - 0.1, a.y()));
            assertFalse(a.contains(a.x() + a.width(), a.y()));
            assertFalse(a.contains(a.x(), a.y() - 0.1));
            assertFalse(a.contains(a.x(), a.y() + a.height()));
            for (int j = i + 1; j < rectangles.size(); j++) {
                var b = rectangles.get(j);
                assertTrue(a.x() + a.width() <= b.x() || b.x() + b.width() <= a.x()
                        || a.y() + a.height() <= b.y() || b.y() + b.height() <= a.y(),
                        () -> "Overlapping controls: " + a + " and " + b);
            }
        }
    }
}
