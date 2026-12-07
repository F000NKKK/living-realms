package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiGridLayoutTest {

    @Test
    void distributesRemainderAcrossColumnsAndKeepsPartialRowAligned() {
        var grid = new UiGridLayout(103, 30, 5, 30, 12, 4);
        assertEquals(3, grid.columns());
        assertEquals(28, grid.contentHeight());
        assertEquals(0, grid.maxScroll());
        assertEquals(new UiGridLayout.Cell(0, 0, 32, 12), grid.cell(0, 0));
        assertEquals(new UiGridLayout.Cell(36, 0, 32, 12), grid.cell(1, 0));
        assertEquals(new UiGridLayout.Cell(72, 0, 31, 12), grid.cell(2, 0));
        assertEquals(new UiGridLayout.Cell(0, 16, 32, 12), grid.cell(3, 0));
        assertEquals(new UiGridLayout.Cell(36, 16, 32, 12), grid.cell(4, 0));
        assertEquals(0, grid.clampScroll(9));
    }

    @Test
    void adaptsToExactWidthAndClampsScrollInNarrowViewport() {
        assertEquals(2, new UiGridLayout(64, 20, 4, 30, 10, 4).columns());
        assertEquals(1, new UiGridLayout(63, 20, 4, 30, 10, 4).columns());
        var grid = new UiGridLayout(15, 20, 3, 30, 10, 4);
        assertEquals(1, grid.columns());
        assertEquals(38, grid.contentHeight());
        assertEquals(18, grid.maxScroll());
        assertEquals(0, grid.clampScroll(-5));
        assertEquals(7, grid.clampScroll(7));
        assertEquals(18, grid.clampScroll(100));
        assertEquals(new UiGridLayout.Cell(0, -18, 15, 10), grid.cell(0, 100));
        assertEquals(new UiGridLayout.Cell(0, 10, 15, 10), grid.cell(2, 100));
        assertEquals(new UiGridLayout.Cell(0, 14, 15, 10), grid.cell(1, -3));
    }

    @Test
    void handlesEmptySingleItemAndZeroGapWithoutPhantomRows() {
        var empty = new UiGridLayout(100, 0, 0, 10, 8, 0);
        assertEquals(1, empty.columns());
        assertEquals(0, empty.contentHeight());
        assertEquals(0, empty.maxScroll());
        assertThrows(IndexOutOfBoundsException.class, () -> empty.cell(0, 0));
        var one = new UiGridLayout(100, 0, 1, 10, 8, 0);
        assertEquals(1, one.columns());
        assertEquals(8, one.contentHeight());
        assertEquals(8, one.maxScroll());
        assertEquals(new UiGridLayout.Cell(0, -8, 100, 8), one.cell(0, 8));
        assertThrows(IndexOutOfBoundsException.class, () -> one.cell(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> one.cell(1, 0));
        var exact = new UiGridLayout(100, 8, 4, 25, 8, 0);
        assertEquals(4, exact.columns());
        assertEquals(new UiGridLayout.Cell(75, 0, 25, 8), exact.cell(3, 0));
    }

    @Test
    void hitTestingClipsViewportAndIgnoresGapsAndEmptyCells() {
        var grid = new UiGridLayout(22, 22, 3, 10, 10, 2);
        assertEquals(3, grid.itemCount());
        assertEquals(22, grid.viewportHeight());
        assertEquals(0, grid.hit(0, 0, 0));
        assertEquals(0, grid.hit(9, 9, 0));
        assertEquals(1, grid.hit(12, 0, 0));
        assertEquals(2, grid.hit(0, 12, 0));
        assertEquals(-1, grid.hit(10, 0, 0));
        assertEquals(-1, grid.hit(0, 10, 0));
        assertEquals(-1, grid.hit(12, 12, 0));
        assertEquals(-1, grid.hit(-1, 0, 0));
        assertEquals(-1, grid.hit(22, 0, 0));
        assertEquals(-1, grid.hit(0, -1, 0));
        assertEquals(-1, grid.hit(0, 22, 0));
        var shortGrid = new UiGridLayout(22, 30, 2, 10, 10, 2);
        assertEquals(-1, shortGrid.hit(0, 20, 0));
        var scrolled = new UiGridLayout(22, 10, 3, 10, 10, 2);
        assertEquals(2, scrolled.hit(0, 0, Integer.MAX_VALUE));
        assertEquals(-1, scrolled.hit(12, 0, 12));
    }

    @Test
    void validatesDimensionsAndRejectsOverflow() {
        assertThrows(IllegalArgumentException.class, () -> new UiGridLayout(0, 1, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiGridLayout(1, -1, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiGridLayout(1, 1, -1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiGridLayout(1, 1, 1, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiGridLayout(1, 1, 1, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiGridLayout(1, 1, 1, 1, 1, -1));
        assertThrows(ArithmeticException.class,
                () -> new UiGridLayout(1, 1, 2, 1, Integer.MAX_VALUE, 1));
        var large = new UiGridLayout(Integer.MAX_VALUE, 1, 1, Integer.MAX_VALUE, 1, Integer.MAX_VALUE);
        assertEquals(new UiGridLayout.Cell(0, 0, Integer.MAX_VALUE, 1), large.cell(0, 0));
    }
}
