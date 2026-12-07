package io.github.f000nkkk.livingrealms.platform.ui.layout;

/** Peripheral HUD row budgets in GUI-scaled pixels, independent of Minecraft rendering. */
public final class UiPeripheralHudLayout {

    public static final int MARGIN = 10;
    public static final int PADDING = 8;
    public static final int SHADOW_OFFSET = 2;
    public static final int HOTBAR_CLEARANCE = 86;
    private static final int MAX_WIDTH = 154;
    private static final int MIN_WIDTH = 64;
    private static final int HORIZONTAL_REGIONS = 3;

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
        int cardWidth = Math.min(MAX_WIDTH, width / HORIZONTAL_REGIONS - MARGIN);
        int noticeY = height - HOTBAR_CLEARANCE;
        int bottom = noticeY - MARGIN;
        if (cardWidth < MIN_WIDTH) {
            var empty = new Card(0, 0, 0, 0);
            return new Layout(empty, empty, empty, noticeY);
        }
        var settings = card(MARGIN, MARGIN, cardWidth, settingsRows, lineHeight, bottom);
        var context = card(width - MARGIN - cardWidth, Math.max(MARGIN, rightTopInset),
                cardWidth, contextRows, lineHeight, bottom);
        int hintY = settings.visible()
                ? settings.y() + cardHeight(settings.rows(), lineHeight) + SHADOW_OFFSET + MARGIN
                : MARGIN;
        var hints = card(MARGIN, hintY, cardWidth, hintRows, lineHeight, bottom);
        return new Layout(settings, context, hints, noticeY);
    }

    private static Card card(int x, int y, int width, int requestedRows, int lineHeight, int bottom) {
        int availableRows = (int) Math.max(0L, ((long) bottom - y - SHADOW_OFFSET - 2 * PADDING) / lineHeight);
        return new Card(x, y, width, Math.min(requestedRows, availableRows));
    }

    public static int cardHeight(int rows, int lineHeight) {
        return 2 * PADDING + rows * lineHeight;
    }
}
