package io.github.f000nkkk.livingrealms.platform.ui.widget;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UiTextHistoryTest {
    @Test
    void wholeSnapshotsAreIsolatedAndNoOpPreservesRedo() {
        String[] fields = {"a", "b"};
        var history = new UiTextHistory(fields);
        assertFalse(history.undo(fields));
        assertFalse(history.redo(fields));
        fields[0] = "c";
        assertTrue(history.record(fields));
        fields[1] = "d";
        assertTrue(history.record(fields));
        assertFalse(history.record(fields));
        assertTrue(history.undo(fields));
        assertArrayEquals(new String[]{"c", "b"}, fields);
        assertFalse(history.record(fields));
        assertTrue(history.redo(fields));
        assertArrayEquals(new String[]{"c", "d"}, fields);
        assertTrue(history.undo(fields));
        assertTrue(history.undo(fields));
        assertArrayEquals(new String[]{"a", "b"}, fields);
        assertFalse(history.undo(fields));
        fields[0] = "e";
        assertTrue(history.record(fields));
        assertFalse(history.redo(fields));
        assertTrue(history.undo(fields));
        assertArrayEquals(new String[]{"a", "b"}, fields);
        assertTrue(history.redo(fields));
        assertArrayEquals(new String[]{"e", "b"}, fields);
    }

    @Test
    void ringRetainsLast32EditsAcrossWrapAndBranching() {
        String[] fields = {"0", "stable"};
        var history = new UiTextHistory(fields);
        int total = UiTextHistory.UNDO_LIMIT * 3;
        for (int i = 1; i <= total; i++) {
            fields[0] = Integer.toString(i);
            assertTrue(history.record(fields));
        }
        for (int i = total - 1; i >= total - UiTextHistory.UNDO_LIMIT; i--) {
            assertTrue(history.undo(fields));
            assertArrayEquals(new String[]{Integer.toString(i), "stable"}, fields);
        }
        assertFalse(history.undo(fields));
        for (int i = total - UiTextHistory.UNDO_LIMIT + 1; i <= total; i++) {
            assertTrue(history.redo(fields));
            assertArrayEquals(new String[]{Integer.toString(i), "stable"}, fields);
        }
        assertFalse(history.redo(fields));
        assertTrue(history.undo(fields));
        assertTrue(history.undo(fields));
        fields[1] = "branch";
        assertTrue(history.record(fields));
        assertFalse(history.redo(fields));
        assertTrue(history.undo(fields));
        assertArrayEquals(new String[]{Integer.toString(total - 2), "stable"}, fields);
        assertTrue(history.redo(fields));
        assertArrayEquals(new String[]{Integer.toString(total - 2), "branch"}, fields);
    }
}
