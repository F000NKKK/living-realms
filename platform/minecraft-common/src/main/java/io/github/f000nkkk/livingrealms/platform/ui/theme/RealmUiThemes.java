package io.github.f000nkkk.livingrealms.platform.ui.theme;

/** Built-in presentation defaults; no dependency on wand, trade, or a particular screen. */
public final class RealmUiThemes {

    private static final int ACTION_WIDTH = 112;
    private static final int ACTION_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int PANEL_PADDING = 8;
    private static final int BORDER_WIDTH = 1;
    private static final int TEXT_PADDING = 4;

    private static final int PANEL = 0xFF20262B;
    private static final int BORDER = 0xFF53616B;
    private static final int TEXT = 0xFFF2F4F5;
    private static final int MUTED = 0xFFABB8C0;
    private static final int ACCENT = 0xFF84C8B2;
    private static final int WARNING = 0xFFFFC078;
    private static final int NORMAL = 0xFF303A42;
    private static final int HOVER = 0xFF40515A;
    private static final int FOCUS = 0xFF384A45;
    private static final int PRESSED = 0xFF25372F;
    private static final int DISABLED = 0xFF282E33;
    private static final int DISABLED_TEXT = 0xFF85919A;

    public static final UiTheme DEFAULT = new UiTheme(
            new UiMetrics(ACTION_WIDTH, ACTION_HEIGHT, GAP, PANEL_PADDING, BORDER_WIDTH, TEXT_PADDING),
            new UiButtonPalette(new UiButtonStyle(NORMAL, BORDER, TEXT),
                    new UiButtonStyle(HOVER, ACCENT, TEXT),
                    new UiButtonStyle(FOCUS, ACCENT, TEXT),
                    new UiButtonStyle(PRESSED, ACCENT, TEXT),
                    new UiButtonStyle(DISABLED, BORDER, DISABLED_TEXT)),
            PANEL, BORDER, TEXT, MUTED, ACCENT, WARNING);

    private RealmUiThemes() {}
}
