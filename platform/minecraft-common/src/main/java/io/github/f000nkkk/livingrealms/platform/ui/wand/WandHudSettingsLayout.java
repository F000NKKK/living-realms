package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateLayout.Rect;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Immutable geometry used for painting and hit testing the local HUD settings. */
public record WandHudSettingsLayout(Rect panel, Rect title, Rect scaleCaption, Rect scale,
        Rect opacityCaption, Rect opacity, Rect backdropCaption, Rect backdrop, Rect preview, Rect status,
        Rect reset, Rect cancel, Rect save) {
    private static final int MAX_WIDTH = 340;
    private static final int MIN_CONTENT_WIDTH = 132;
    private static final int PREVIEW_HEIGHT = 28;
    private static final int BUTTONS = 3;
    private static final int COMPACT_PADDING = 4;
    private static final int COMPACT_GAP = 2;
    private static final int COMPACT_CONTROL_HEIGHT = 14;
    private static final int CONTROL_TEXT_CLEARANCE = 4;

    public enum Control {
        SCALE("hud_settings_scale"), OPACITY("hud_settings_opacity"), BACKDROP("hud_settings_backdrop"),
        RESET("hud_settings_reset"),
        CANCEL("hud_settings_cancel"), SAVE("hud_settings_save");

        private static final Control[] ORDER = values();
        private final String key;

        Control(String key) { this.key = key; }
        public String key() { return key; }
        public boolean isSlider() { return this == SCALE || this == OPACITY || this == BACKDROP; }
        public Control cycle(boolean forward) {
            return ORDER[Math.floorMod(ordinal() + (forward ? 1 : -1), ORDER.length)];
        }
    }

    public static Option<WandHudSettingsLayout> fit(int width, int height, int fontHeight, UiMetrics metrics) {
        int minimumControlHeight = fontHeight + CONTROL_TEXT_CLEARANCE;
        var normal = fit(width, height, fontHeight, metrics.panelPadding(), metrics.gap(),
                Math.max(metrics.actionHeight(), minimumControlHeight));
        if (normal.isSome()) {
            return normal;
        }
        // Keep every setting, including the preview and explicit save/cancel, accessible
        // when a high game GUI scale reduces the logical viewport.
        return fit(width, height, fontHeight, COMPACT_PADDING, COMPACT_GAP,
                Math.max(COMPACT_CONTROL_HEIGHT, minimumControlHeight));
    }

    private static Option<WandHudSettingsLayout> fit(int width, int height, int fontHeight,
            int pad, int gap, int control) {
        int line = fontHeight + gap;
        int panelWidth = Math.min(MAX_WIDTH, width - 2 * pad);
        int inner = panelWidth - 2 * pad;
        int panelHeight = 2 * pad + 5 * line + 4 * control + 5 * gap;
        int totalHeight = panelHeight + gap + PREVIEW_HEIGHT;
        if (inner < MIN_CONTENT_WIDTH || height < totalHeight + 2 * pad) {
            return none();
        }
        int x = (width - panelWidth) / 2;
        int y = (height - totalHeight) / 2;
        var panel = new Rect(x, y, panelWidth, panelHeight);
        x += pad;
        y += pad;
        var title = new Rect(x, y, inner, line);
        y += line + gap;
        var scaleCaption = new Rect(x, y, inner, line);
        y += line;
        var scale = new Rect(x, y, inner, control);
        y += control + gap;
        var opacityCaption = new Rect(x, y, inner, line);
        y += line;
        var opacity = new Rect(x, y, inner, control);
        y += control + gap;
        var backdropCaption = new Rect(x, y, inner, line);
        y += line;
        var backdrop = new Rect(x, y, inner, control);
        y += control + gap;
        // Outside the settings background: compare filtered scene with the actual world.
        var preview = new Rect(x, panel.y() + panel.height() + gap, inner, PREVIEW_HEIGHT);
        var status = new Rect(x, y, inner, line);
        y += line + gap;
        int buttonWidth = (inner - (BUTTONS - 1) * gap) / BUTTONS;
        int cancelX = x + buttonWidth + gap;
        int saveX = cancelX + buttonWidth + gap;
        return some(new WandHudSettingsLayout(panel, title, scaleCaption, scale, opacityCaption, opacity,
                backdropCaption, backdrop, preview, status, new Rect(x, y, buttonWidth, control), new Rect(cancelX, y, buttonWidth, control),
                new Rect(saveX, y, x + inner - saveX, control)));
    }

    public Rect caption(Control control) {
        return switch (control) {
            case SCALE -> scaleCaption;
            case OPACITY -> opacityCaption;
            case BACKDROP -> backdropCaption;
            case RESET, CANCEL, SAVE -> throw new IllegalArgumentException("Control has no slider caption");
        };
    }

    public Rect control(Control control) {
        return switch (control) {
            case SCALE -> scale;
            case OPACITY -> opacity;
            case BACKDROP -> backdrop;
            case RESET -> reset;
            case CANCEL -> cancel;
            case SAVE -> save;
        };
    }

    public Option<Control> hit(double x, double y) {
        for (var control : Control.ORDER) {
            if (control(control).contains(x, y)) {
                return some(control);
            }
        }
        return none();
    }
}
