package io.github.f000nkkk.livingrealms.platform.ui.widget;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UiTextSelectionTest {
    @Test
    void rangeCrossesAnchorAndCollapsesTowardRequestedEdge() {
        var selection = new UiTextSelection();
        selection.place(3, 6, false);
        selection.move(false, 6, true);
        assertEquals(2, selection.caret());
        assertEquals(2, selection.start());
        assertEquals(3, selection.end());
        assertTrue(selection.hasRange());
        selection.move(true, 6, true);
        assertFalse(selection.hasRange());
        selection.move(true, 6, true);
        assertEquals(3, selection.start());
        assertEquals(4, selection.end());
        selection.move(false, 6, false);
        assertEquals(3, selection.caret());
        assertFalse(selection.hasRange());
        selection.selectAll(6);
        selection.move(true, 6, false);
        assertEquals(6, selection.caret());
        selection.move(true, 6, false);
        assertEquals(6, selection.caret());
        selection.place(-10, 6, true);
        assertEquals(0, selection.start());
        assertEquals(6, selection.end());
        selection.place(100, 6, false);
        assertEquals(6, selection.start());
        assertEquals(6, selection.end());
        selection.selectAll(0);
        selection.move(false, 0, false);
        assertEquals(0, selection.caret());
        assertFalse(selection.hasRange());
    }
}
