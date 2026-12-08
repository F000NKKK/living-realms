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
    private static final int TEXT = 0xFFF5F5F7;
    private static final int MUTED = 0xFFB7B7C0;
    private static final int ACCENT = 0xFF93C5FD;
    private static final int WARNING = 0xFFFFC078;
    private static final int NORMAL = 0xCC303036;
    private static final int HOVER = 0xDD40404A;
    private static final int FOCUS = 0xDD354458;
    private static final int PRESSED = 0xDD26364A;
    private static final int DISABLED = 0xCC28282D;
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
