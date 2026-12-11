package io.github.f000nkkk.livingrealms.platform.ui.widget;

/** Client-owned UTF-16 boundary selection. Text storage and validation belong to the caller. */
public final class UiTextSelection {
    private int anchor;
    private int caret;

    public int caret() { return caret; }
    public int start() { return Math.min(anchor, caret); }
    public int end() { return Math.max(anchor, caret); }
    public boolean hasRange() { return anchor != caret; }

    public void selectAll(int length) {
        anchor = 0;
        caret = length;
    }

    public void place(int boundary, int length, boolean extend) {
        caret = Math.clamp(boundary, 0, length);
        if (!extend) {
            anchor = caret;
        }
    }

    public void move(boolean forward, int length, boolean extend) {
        if (!extend && hasRange()) {
            place(forward ? end() : start(), length, false);
        } else {
            place(caret + (forward ? 1 : -1), length, extend);
        }
    }
}
