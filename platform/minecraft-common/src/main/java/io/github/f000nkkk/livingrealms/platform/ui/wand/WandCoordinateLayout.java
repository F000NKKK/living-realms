package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Content-relative form layout. Text, fields, status and buttons occupy disjoint rectangles. */
public final class WandCoordinateLayout {
    public record Rect(int x, int y, int width, int height) {
        public boolean contains(double px, double py) {
            return px >= x && px < (long) x + width && py >= y && py < (long) y + height;
        }
    }

    private final int height;
    private final Rect title;
    private final Rect status;
    private final Rect hint;
    private final Rect[] labels = new Rect[WandCoordinateEditor.FIELDS];
    private final Rect[] fields = new Rect[WandCoordinateEditor.FIELDS];
    private final Rect[] actions = new Rect[2];

    private WandCoordinateLayout(int width, int textHeight, int gap, int controlHeight, int fieldGap) {
        int firstLabelY = textHeight + 2 * gap;
        int groupPitch = textHeight + gap + controlHeight + 2 * gap;
        int statusY = firstLabelY + 2 * groupPitch;
        int hintY = statusY + textHeight + gap;
        int buttonY = hintY + textHeight + 2 * gap;
        height = buttonY + controlHeight;
        int cellWidth = (width - 2 * fieldGap) / WandCoordinateEditor.AXES;
        var columns = new UiGridLayout(width, controlHeight, WandCoordinateEditor.AXES,
                cellWidth, controlHeight, fieldGap);
        var buttons = new UiGridLayout(width, controlHeight, 2, (width - fieldGap) / 2, controlHeight, fieldGap);
        title = new Rect(0, 0, width, textHeight);
        status = new Rect(0, statusY, width, textHeight);
        hint = new Rect(0, hintY, width, textHeight);
        for (int i = 0; i < fields.length; i++) {
            var cell = columns.cell(i % WandCoordinateEditor.AXES, 0);
            int y = firstLabelY + (i / WandCoordinateEditor.AXES) * groupPitch;
            labels[i] = new Rect(cell.x(), y, cell.width(), textHeight);
            fields[i] = new Rect(cell.x(), y + textHeight + gap, cell.width(), controlHeight);
        }
        for (int i = 0; i < actions.length; i++) {
            var cell = buttons.cell(i, 0);
            actions[i] = new Rect(cell.x(), buttonY, cell.width(), controlHeight);
        }
    }

    /** Choose normal spacing when it fits, otherwise a smaller but still non-overlapping form. */
    public static Option<WandCoordinateLayout> fit(int width, int availableHeight, int textHeight,
            int minimumFieldWidth, UiMetrics metrics) {
        int gap = Math.max(2, metrics.gap());
        int control = Math.max(metrics.actionHeight(), textHeight + 2 * gap);
        if (!widthFits(width, minimumFieldWidth, gap)) {
            return compact(width, availableHeight, textHeight, minimumFieldWidth);
        }
        var normal = new WandCoordinateLayout(width, textHeight, gap, control, gap);
        return normal.height <= availableHeight ? some(normal)
                : compact(width, availableHeight, textHeight, minimumFieldWidth);
    }

    private static Option<WandCoordinateLayout> compact(int width, int availableHeight,
            int textHeight, int minimumFieldWidth) {
        int gap = 2;
        if (!widthFits(width, minimumFieldWidth, gap)) {
            return none();
        }
        var layout = new WandCoordinateLayout(width, textHeight, gap, textHeight + 2 * gap, gap);
        return layout.height <= availableHeight ? some(layout) : none();
    }

    private static boolean widthFits(int width, int minimumFieldWidth, int gap) {
        return width >= 3L * Math.max(1, minimumFieldWidth) + 2L * gap;
    }

    public int height() { return height; }
    public Rect title() { return title; }
    public Rect status() { return status; }
    public Rect hint() { return hint; }
    public Rect label(int index) { return labels[index]; }
    public Rect field(int index) { return fields[index]; }
    public Rect button(int index) { return actions[index]; }

    /** Shared half-open hit test: labels, gaps, status and buttons never count as numeric fields. */
    public Option<Integer> fieldAt(double x, double y) {
        for (int index = 0; index < fields.length; index++) {
            if (fields[index].contains(x, y)) {
                return some(index);
            }
        }
        return none();
    }
}
