package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateLayout.Rect;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Immutable geometry used for painting and hit testing the local HUD settings. */
public record WandHudSettingsLayout(Rect panel, Rect title, Rect scaleCaption, Rect scale,
        Rect opacityCaption, Rect opacity, Rect preview, Rect status, Rect reset, Rect cancel, Rect save) {
    private static final int MAX_WIDTH = 280;
    private static final int MIN_CONTENT_WIDTH = 132;
    private static final int PREVIEW_HEIGHT = 28;
    private static final int BUTTONS = 3;

    public enum Control {
        SCALE("hud_settings_scale"), OPACITY("hud_settings_opacity"), RESET("hud_settings_reset"),
        CANCEL("hud_settings_cancel"), SAVE("hud_settings_save");

        private static final Control[] ORDER = values();
        private final String key;

        Control(String key) { this.key = key; }
        public String key() { return key; }
        public boolean isSlider() { return this == SCALE || this == OPACITY; }
        public Control cycle(boolean forward) {
            return ORDER[Math.floorMod(ordinal() + (forward ? 1 : -1), ORDER.length)];
        }
    }

    public static Option<WandHudSettingsLayout> fit(int width, int height, int fontHeight, UiMetrics metrics) {
        int pad = metrics.panelPadding();
        int gap = metrics.gap();
        int line = fontHeight + gap;
        int control = metrics.actionHeight();
        int panelWidth = Math.min(MAX_WIDTH, width - 2 * pad);
        int inner = panelWidth - 2 * pad;
        int panelHeight = 2 * pad + 4 * line + 3 * control + PREVIEW_HEIGHT + 5 * gap;
        if (inner < MIN_CONTENT_WIDTH || height < panelHeight + 2 * pad) {
            return none();
        }
        int x = (width - panelWidth) / 2;
        int y = (height - panelHeight) / 2;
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
        var preview = new Rect(x, y, inner, PREVIEW_HEIGHT);
        y += PREVIEW_HEIGHT + gap;
        var status = new Rect(x, y, inner, line);
        y += line + gap;
        int buttonWidth = (inner - (BUTTONS - 1) * gap) / BUTTONS;
        int cancelX = x + buttonWidth + gap;
        int saveX = cancelX + buttonWidth + gap;
        return some(new WandHudSettingsLayout(panel, title, scaleCaption, scale, opacityCaption, opacity,
                preview, status, new Rect(x, y, buttonWidth, control), new Rect(cancelX, y, buttonWidth, control),
                new Rect(saveX, y, x + inner - saveX, control)));
    }

    public Rect caption(Control control) {
        return control == Control.SCALE ? scaleCaption : opacityCaption;
    }

    public Rect control(Control control) {
        return switch (control) {
            case SCALE -> scale;
            case OPACITY -> opacity;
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
