package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Client-thread cache of immutable panel geometry shared by extraction and input. */
public final class WandPanelLayout {
    private static final int MAX_WIDTH = 320;
    private static final int MAX_MENU_WIDTH = 380;
    private static final int MAX_MENU_HEIGHT = 280;
    private static final int MENU_ACTION_WIDTH = 148;
    private static final int MENU_ACTION_HEIGHT = 26;
    private static final int MENU_GAP = 6;
    private static final int MENU_PADDING = 10;
    private static final int MIN_MENU_WIDTH = 184;
    private static final int MAX_HEIGHT = 208;
    private static final int MAX_SUMMARY_ROWS = 4;
    private static final int INDICATOR_WIDTH = 4;

    public enum Mode { MENU, FORM, DETAILS, CONFIRMATION }

    /** Larger screen controls without changing the compact HUD or coordinate form. */
    public static UiMetrics advancedMetrics(UiMetrics base) {
        return new UiMetrics(Math.max(base.minimumActionWidth(), MENU_ACTION_WIDTH),
                Math.max(base.actionHeight(), MENU_ACTION_HEIGHT), Math.max(base.gap(), MENU_GAP),
                Math.max(base.panelPadding(), MENU_PADDING), base.borderWidth(), base.textPadding());
    }

    public record Input(int width, int height, int fontHeight, int widestText,
            int minimumFieldWidth, int summaryCount, int actionCount, Mode mode, UiMetrics metrics) {}

    public record Panel(int x, int y, int width, int height, int contentX, int contentY,
            int contentWidth, int lineHeight, int headerHeight, int innerHeight, int summaryRows,
            int actionY, int actionHeight, int actionWidth, int indicatorWidth, Option<WandCoordinateLayout> form) {

        /** Entire panel, including border/padding; world picking must not pass through it. */
        public boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < (long) x + width
                    && mouseY >= y && mouseY < (long) y + height;
        }

        public boolean containsAction(double x, double y) {
            return x >= contentX && x < (long) contentX + actionWidth
                    && y >= actionY && y < (long) actionY + actionHeight;
        }

        public boolean containsScrollbar(double x, double y) {
            return x >= (long) contentX + contentWidth - indicatorWidth
                    && x < (long) contentX + contentWidth
                    && y >= actionY && y < (long) actionY + actionHeight;
        }

        public boolean containsLine(int mouseX, int mouseY, int rowY) {
            return mouseX >= contentX && mouseX < (long) contentX + contentWidth
                    && mouseY >= rowY && mouseY < (long) rowY + lineHeight;
        }

        /** Selector rectangles exclude the visible gap below each row. */
        public boolean containsSelector(int mouseX, int mouseY, int rowY, int gap) {
            return containsLine(mouseX, mouseY, rowY) && mouseY < (long) rowY + lineHeight - gap;
        }

        public boolean containsHeader(double x, double y) {
            return x >= contentX && x < (long) contentX + contentWidth
                    && y >= contentY && y < (long) contentY + headerHeight;
        }

        public int relativeX(double x) { return (int) Math.floor(x - contentX); }
        public int relativeY(double y) { return (int) Math.floor(y - actionY); }
    }

    private Input previous;
    private Option<Panel> cached = none();

    public Option<Panel> resolve(Input input) {
        if (!input.equals(previous)) {
            cached = calculate(input);
            previous = input;
        }
        return cached;
    }

    private static Option<Panel> calculate(Input input) {
        var metrics = input.metrics();
        int padding = metrics.panelPadding();
        int gap = metrics.gap();
        boolean menu = input.mode() == Mode.MENU;
        int lineHeight = menu ? Math.max(input.fontHeight() + gap, metrics.actionHeight())
                : input.fontHeight() + gap;
        int desiredWidth = MAX_WIDTH;
        if (menu) {
            int minimum = input.actionCount() > 0
                    ? 2 * metrics.minimumActionWidth() + gap + 2 * padding : MIN_MENU_WIDTH;
            desiredWidth = Math.min(MAX_MENU_WIDTH,
                    Math.max(minimum, input.widestText() + 2 * padding + 2 * metrics.textPadding()));
        }
        int width = Math.min(desiredWidth, input.width() - 2 * padding);
        int contentWidth = width - 2 * padding;
        int available = input.height() - 4 * padding;
        int headerHeight = menu ? Math.max(lineHeight, metrics.actionHeight()) : lineHeight;
        int headerSpace = headerHeight + (menu ? gap : 0);
        // Never expose controls when the header and footer cannot both fit.
        if (contentWidth <= 0 || available < headerSpace + lineHeight) {
            return none();
        }
        int count = menu || input.mode() == Mode.CONFIRMATION ? input.actionCount() : 0;
        int summaryCount = Math.min(input.summaryCount(), MAX_SUMMARY_ROWS);
        int indicator = count > 0 && contentWidth > INDICATOR_WIDTH + gap ? INDICATOR_WIDTH : 0;
        int actionWidth = indicator == 0 ? contentWidth : contentWidth - indicator - gap;
        int actionContent = new UiGridLayout(actionWidth, 0, count, metrics.minimumActionWidth(),
                metrics.actionHeight(), gap).contentHeight();
        var form = input.mode() == Mode.FORM
                ? WandCoordinateLayout.fit(contentWidth, available, input.fontHeight(),
                        input.minimumFieldWidth(), metrics)
                : io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.<WandCoordinateLayout>none();
        int maxInner = Math.max(headerSpace + lineHeight, (menu ? MAX_MENU_HEIGHT : MAX_HEIGHT) - 2 * padding);
        int preferred = switch (input.mode()) {
            case MENU -> Math.min(maxInner, headerSpace + (summaryCount + 1) * lineHeight
                    + (actionContent == 0 ? 0 : actionContent + gap));
            case FORM -> form.map(WandCoordinateLayout::height).unwrapOr(2 * lineHeight);
            case DETAILS, CONFIRMATION -> maxInner;
        };
        int inner = Math.min(available, preferred);
        int free = inner - headerSpace - lineHeight;
        int actionRow = metrics.actionHeight() + gap;
        int reserved = count > 0 && free >= actionRow ? actionRow : 0;
        int maxSummary = Math.max(0, (free - reserved) / lineHeight);
        int rows = input.mode() == Mode.CONFIRMATION ? maxSummary : Math.min(maxSummary, summaryCount);
        int actionHeight = reserved == 0 ? 0 : Math.max(0, free - rows * lineHeight - gap);
        // Do not publish even a partially visible first action.
        if (actionHeight == 0) {
            indicator = 0;
            actionWidth = contentWidth;
        }
        int height = inner + 2 * padding;
        // On wide viewports keep a full panel-width of space around the world centre.
        int x = input.mode() == Mode.FORM && form.isSome() && input.width() >= 2L * (width + 2 * padding)
                ? padding : (input.width() - width) / 2;
        int y = (input.height() - height) / 2;
        int contentX = x + padding;
        int contentY = y + padding;
        return some(new Panel(x, y, width, height, contentX, contentY, contentWidth, lineHeight,
                headerHeight, inner, rows, contentY + headerSpace + rows * lineHeight,
                actionHeight, actionWidth, indicator, form));
    }
}
