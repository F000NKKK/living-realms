package io.github.f000nkkk.livingrealms.platform.ui.layout;

/**
 * Immutable responsive grid in GUI-scaled pixels, independent of rendering and input APIs.
 * Cells are viewport-relative; callers clip painting and input to the viewport.
 */
public final class UiGridLayout {

    public record Cell(int x, int y, int width, int height) {}

    private final int itemCount;
    private final int columns;
    private final int cellHeight;
    private final int gap;
    private final int baseWidth;
    private final int extraWidth;
    private final int contentHeight;
    private final int viewportHeight;
    private final int viewportWidth;

    /**
     * Fit as many columns as possible without shrinking below the preferred minimum,
     * except a single column in a narrower viewport. Distribute spare pixels left to right.
     */
    public UiGridLayout(int viewportWidth, int viewportHeight, int itemCount,
            int minimumCellWidth, int cellHeight, int gap) {
        if (viewportWidth <= 0 || viewportHeight < 0 || itemCount < 0
                || minimumCellWidth <= 0 || cellHeight <= 0 || gap < 0) {
            throw new IllegalArgumentException("Invalid UI grid dimensions");
        }
        this.itemCount = itemCount;
        this.cellHeight = cellHeight;
        this.gap = gap;
        this.viewportHeight = viewportHeight;
        this.viewportWidth = viewportWidth;
        long fitting = ((long) viewportWidth + gap) / ((long) minimumCellWidth + gap);
        columns = Math.max(1, (int) Math.min(itemCount, fitting));
        int availableWidth = viewportWidth - (columns - 1) * gap;
        baseWidth = availableWidth / columns;
        extraWidth = availableWidth % columns;
        long rows = ((long) itemCount + columns - 1) / columns;
        contentHeight = rows == 0 ? 0
                : Math.toIntExact(rows * cellHeight + (rows - 1) * gap);
    }

    public int itemCount() {
        return itemCount;
    }

    public int viewportHeight() {
        return viewportHeight;
    }

    /** Index at the clipped viewport coordinate, or -1 in gaps/outside cells. */
    public int hit(int x, int y, int scroll) {
        if (x < 0 || x >= viewportWidth || y < 0 || y >= viewportHeight) {
            return -1;
        }
        long contentY = (long) y + clampScroll(scroll);
        long pitch = (long) cellHeight + gap;
        if (contentY >= contentHeight || contentY % pitch >= cellHeight) {
            return -1;
        }
        int row = (int) (contentY / pitch);
        for (int column = 0; column < columns; column++) {
            long index = (long) row * columns + column;
            if (index >= itemCount) {
                break;
            }
            var cell = cell((int) index, scroll);
            if (x >= cell.x() && x < (long) cell.x() + cell.width()) {
                return (int) index;
            }
        }
        return -1;
    }

    public int columns() {
        return columns;
    }

    public int contentHeight() {
        return contentHeight;
    }

    public int maxScroll() {
        return Math.max(0, contentHeight - viewportHeight);
    }

    public int clampScroll(int scroll) {
        return Math.clamp(scroll, 0, maxScroll());
    }

    /** Return one cell at a clamped vertical scroll offset, even if it is outside the viewport. */
    public Cell cell(int index, int scroll) {
        if (index < 0 || index >= itemCount) {
            throw new IndexOutOfBoundsException(index);
        }
        int column = index % columns;
        int row = index / columns;
        int x = column * baseWidth + Math.min(column, extraWidth) + column * gap;
        int width = baseWidth + (column < extraWidth ? 1 : 0);
        int y = Math.toIntExact((long) row * ((long) cellHeight + gap) - clampScroll(scroll));
        return new Cell(x, y, width, cellHeight);
    }
}
