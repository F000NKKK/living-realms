package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.Arrays;

/** Bounded client-side history for trusted fixed-width text forms. One flat ring, no per-edit snapshots. */
public final class UiTextHistory {
    public static final int UNDO_LIMIT = 32;
    private static final int CAPACITY = UNDO_LIMIT + 1;
    private final int width;
    private final String[] entries;
    private int start;
    private int cursor;
    private int size = 1;

    public UiTextHistory(String[] initial) {
        width = initial.length;
        entries = new String[CAPACITY * width];
        System.arraycopy(initial, 0, entries, 0, width);
    }

    private int offset(int index) {
        return ((start + index) % CAPACITY) * width;
    }

    /** Record a complete atomic edit. Unchanged input does not discard the redo branch. */
    public boolean record(String[] values) {
        int current = offset(cursor);
        if (Arrays.equals(entries, current, current + width, values, 0, width)) {
            return false;
        }
        // Release references from the abandoned redo branch.
        for (int i = cursor + 1; i < size; i++) {
            int from = offset(i);
            Arrays.fill(entries, from, from + width, null);
        }
        if (cursor == UNDO_LIMIT) {
            start = (start + 1) % CAPACITY;
            cursor--;
        }
        cursor++;
        size = cursor + 1;
        System.arraycopy(values, 0, entries, offset(cursor), width);
        return true;
    }

    public boolean undo(String[] target) {
        if (cursor == 0) {
            return false;
        }
        cursor--;
        System.arraycopy(entries, offset(cursor), target, 0, width);
        return true;
    }

    public boolean redo(String[] target) {
        if (cursor + 1 == size) {
            return false;
        }
        cursor++;
        System.arraycopy(entries, offset(cursor), target, 0, width);
        return true;
    }
}
