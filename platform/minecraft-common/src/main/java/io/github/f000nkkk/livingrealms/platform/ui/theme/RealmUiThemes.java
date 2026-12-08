package io.github.f000nkkk.livingrealms.platform.ui.theme;

/** Built-in presentation defaults; no dependency on wand, trade, or a particular screen. */
public final class RealmUiThemes {

    private static final int ACTION_WIDTH = 112;
    private static final int ACTION_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int PANEL_PADDING = 8;
    private static final int BORDER_WIDTH = 1;
    private static final int TEXT_PADDING = 4;

    private static final int PANEL = 0xD9202024;
    private static final int BORDER = 0xFF51515A;
    public static final int TEXT = 0xFFF5F5F7;
    public static final int MUTED = 0xFFB7B7C0;
    public static final int ACCENT = 0xFF93C5FD;
    public static final int WARNING = 0xFFFFC078;
    private static final int NORMAL = 0x485F646C;
    private static final int HOVER = 0x705F646C;
    private static final int FOCUS = 0x603B5875;
    private static final int PRESSED = 0x903B5875;
    private static final int DISABLED = 0x245F646C;
    private static final int CONTROL_BORDER = 0x205F646C;
    private static final int FOCUS_BORDER = 0xB093C5FD;
    private static final int DISABLED_TEXT = 0xFF85919A;

    public static final UiTheme DEFAULT = new UiTheme(
            new UiMetrics(ACTION_WIDTH, ACTION_HEIGHT, GAP, PANEL_PADDING, BORDER_WIDTH, TEXT_PADDING),
            new UiButtonPalette(new UiButtonStyle(NORMAL, CONTROL_BORDER, TEXT),
                    new UiButtonStyle(HOVER, CONTROL_BORDER, TEXT),
                    new UiButtonStyle(FOCUS, FOCUS_BORDER, TEXT),
                    new UiButtonStyle(PRESSED, FOCUS_BORDER, TEXT),
                    new UiButtonStyle(DISABLED, CONTROL_BORDER, DISABLED_TEXT)),
            PANEL, BORDER, TEXT, MUTED, ACCENT, WARNING);

    private RealmUiThemes() {}
}
