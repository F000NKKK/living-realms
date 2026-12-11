package io.github.f000nkkk.livingrealms.platform.ui.layout;

/** Client-owned scroll position for a read-only list of wrapped text lines. */
public final class UiLineScroll {

    private int lineCount;
    private int visibleRows;
    private int first;

    public void update(int lineCount, int visibleRows) {
        if (lineCount < 0 || visibleRows < 0) {
            throw new IllegalArgumentException("Invalid text viewport");
        }
        this.lineCount = lineCount;
        this.visibleRows = visibleRows;
        first = Math.min(first, maxFirst());
    }

    public void scrollBy(int rows) {
        first = (int) Math.clamp((long) first + rows, 0L, (long) maxFirst());
    }

    public int first() {
        return first;
    }

    public int end() {
        return (int) Math.min(lineCount, (long) first + visibleRows);
    }

    private int maxFirst() {
        return Math.max(0, lineCount - visibleRows);
    }
}
