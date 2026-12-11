package io.github.f000nkkk.livingrealms.platform.ui.layout;

/** Peripheral HUD row budgets in GUI-scaled pixels, independent of Minecraft rendering. */
public final class UiPeripheralHudLayout {

    public static final int MARGIN = 10;
    public static final int PADDING = 8;
    public static final int SHADOW_OFFSET = 2;
    public static final int HOTBAR_CLEARANCE = 86;
    private static final int MAX_LEFT_WIDTH = 340;
    private static final int MAX_RIGHT_WIDTH = 270;
    private static final int MIN_WIDTH = 64;
    private static final int LEFT_WIDTH_PERCENT = 35;
    private static final int RIGHT_WIDTH_PERCENT = 28;
    private static final int PERCENT = 100;

    public record Card(int x, int y, int width, int rows) {
        public boolean visible() {
            return rows > 0;
        }
    }

    public record Layout(Card settings, Card context, Card hints, int noticeY) {}

    private UiPeripheralHudLayout() {}

    public static Layout calculate(int width, int height, int lineHeight,
            int settingsRows, int contextRows, int hintRows, int rightTopInset) {
        if (width < 0 || height < 0 || lineHeight <= 0
                || settingsRows < 0 || contextRows < 0 || hintRows < 0 || rightTopInset < 0) {
            throw new IllegalArgumentException("Invalid HUD dimensions");
        }
        int leftWidth = boundedWidth(width, LEFT_WIDTH_PERCENT, MAX_LEFT_WIDTH);
        int rightWidth = boundedWidth(width, RIGHT_WIDTH_PERCENT, MAX_RIGHT_WIDTH);
        int noticeY = height - HOTBAR_CLEARANCE;
        int bottom = noticeY - MARGIN;
        if (rightWidth < MIN_WIDTH) {
            var empty = new Card(0, 0, 0, 0);
            return new Layout(empty, empty, empty, noticeY);
        }
        var settings = card(MARGIN, MARGIN, leftWidth, settingsRows, lineHeight, bottom);
        var context = card(width - MARGIN - rightWidth, Math.max(MARGIN, rightTopInset),
                rightWidth, contextRows, lineHeight, bottom);
        int hintY = settings.visible()
                ? settings.y() + cardHeight(settings.rows(), lineHeight) + SHADOW_OFFSET + MARGIN
                : MARGIN;
        var hints = card(MARGIN, hintY, leftWidth, hintRows, lineHeight, bottom);
        return new Layout(settings, context, hints, noticeY);
    }

    private static int boundedWidth(int viewport, int percent, int maximum) {
        return Math.min(maximum, (int) ((long) viewport * percent / PERCENT) - MARGIN);
    }

    private static Card card(int x, int y, int width, int requestedRows, int lineHeight, int bottom) {
        int availableRows = (int) Math.max(0L, ((long) bottom - y - SHADOW_OFFSET - 2 * PADDING) / lineHeight);
        return new Card(x, y, width, Math.min(requestedRows, availableRows));
    }

    public static int cardHeight(int rows, int lineHeight) {
        return 2 * PADDING + rows * lineHeight;
    }
}
