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

    private final int width;
    private final int textHeight;
    private final int gap;
    private final int controlHeight;
    private final int groupPitch;
    private final int firstLabelY;
    private final int statusY;
    private final int hintY;
    private final int buttonY;
    private final int height;
    private final UiGridLayout columns;
    private final UiGridLayout buttons;

    private WandCoordinateLayout(int width, int textHeight, int gap, int controlHeight, int fieldGap) {
        this.width = width;
        this.textHeight = textHeight;
        this.gap = gap;
        this.controlHeight = controlHeight;
        firstLabelY = textHeight + 2 * gap;
        groupPitch = textHeight + gap + controlHeight + 2 * gap;
        statusY = firstLabelY + 2 * groupPitch;
        hintY = statusY + textHeight + gap;
        buttonY = hintY + textHeight + 2 * gap;
        height = buttonY + controlHeight;
        int cellWidth = (width - 2 * fieldGap) / WandCoordinateEditor.AXES;
        columns = new UiGridLayout(width, controlHeight, WandCoordinateEditor.AXES,
                cellWidth, controlHeight, fieldGap);
        buttons = new UiGridLayout(width, controlHeight, 2, (width - fieldGap) / 2, controlHeight, fieldGap);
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
    public Rect title() { return new Rect(0, 0, width, textHeight); }
    public Rect status() { return new Rect(0, statusY, width, textHeight); }
    public Rect hint() { return new Rect(0, hintY, width, textHeight); }

    public Rect label(int index) {
        var field = field(index);
        return new Rect(field.x(), field.y() - textHeight - gap, field.width(), textHeight);
    }

    public Rect field(int index) {
        var cell = columns.cell(index % WandCoordinateEditor.AXES, 0);
        int y = firstLabelY + (index / WandCoordinateEditor.AXES) * groupPitch + textHeight + gap;
        return new Rect(cell.x(), y, cell.width(), controlHeight);
    }

    public Rect button(int index) {
        var cell = buttons.cell(index, 0);
        return new Rect(cell.x(), buttonY, cell.width(), controlHeight);
    }
}
