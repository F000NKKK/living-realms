package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftGlassSurface;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiGlassControls;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferencesDraft;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsLayout;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsPointer;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsLayout.Control;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateLayout.Rect;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiSlider;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Client-local autosaved preferences inside the existing screen; never sends a world action. */
final class WandHudSettings {
    private static final String KEY = "gui.livingrealms.realm.";
    private static final int TRACK_HEIGHT = 2;
    private static final int KNOB_WIDTH = 4;
    private static final int PREVIEW_HEIGHT = 24;
    private static final int PREVIEW_PADDING = 4;
    private static final int SAVE_IDLE_TICKS = 6;
    private final WandClientUi ui;
    private final UiHudPreferencesDraft draft;
    private final WandHudSettingsPointer pointer = new WandHudSettingsPointer();
    private Control focus = Control.SCALE;
    private boolean saveFailed;
    private int saveDelay;

    WandHudSettings(WandClientUi ui) {
        this.ui = ui;
        draft = new UiHudPreferencesDraft(ui.hudPreferences());
    }

    void invalidateLayout() {
        pointer.invalidateLayout();
    }

    void paint(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, int fontHeight,
            int width, int height, int mouseX, int mouseY) {
        var layout = WandHudSettingsLayout.fit(width, height, fontHeight, ui.theme().metrics());
        pointer.paint(layout);
        if (layout.isNone()) {
            painter.textLine(graphics, label("hud_settings_small"), 0, 0, width, ui.theme().warning());
            return;
        }
        layout.inspect(value -> {
            var panel = value.panel();
            var theme = ui.theme();
            painter.panel(graphics, panel.x(), panel.y(), panel.width(), panel.height());
            text(painter, graphics, value.title(), label("hud_settings_title"), theme.accent());
            slider(painter, graphics, value, Control.SCALE, draft.scale());
            slider(painter, graphics, value, Control.OPACITY, draft.opacity());
            slider(painter, graphics, value, Control.BACKDROP, draft.backdrop());
            var preview = value.preview();
            var preferences = draft.preview();
            float scale = preferences.scale();
            var pose = graphics.pose();
            pose.pushMatrix();
            try {
                pose.translate(preview.x(), preview.y());
                pose.scale(scale, scale);
                MinecraftGlassSurface.paintPanel(graphics, 0, 0, preview.width(), PREVIEW_HEIGHT,
                        preferences, preferences.backdropAlpha());
                painter.textLine(graphics, label("hud_settings_preview"), PREVIEW_PADDING, PREVIEW_PADDING,
                        preview.width() - 2 * PREVIEW_PADDING, theme.text());
            } finally {
                pose.popMatrix();
            }
            text(painter, graphics, value.status(), label(saveFailed ? "hud_settings_failed"
                            : saveDelay > 0 ? "hud_settings_pending" : "hud_settings_hint"),
                    saveFailed ? theme.warning() : theme.mutedText());
            for (var control : new Control[]{Control.RESET, Control.CLOSE}) {
                var rect = value.control(control);
                boolean active = focus == control || rect.contains(mouseX, mouseY);
                painter.styledControl(graphics, label(control.key()), rect.x(), rect.y(), rect.width(), rect.height(),
                        control == Control.CLOSE ? UiGlassControls.primary(true, active) : UiGlassControls.secondary(active));
            }
        });
    }

    private void slider(MinecraftUiRenderer painter, GuiGraphicsExtractor graphics, WandHudSettingsLayout layout,
            Control control, UiSlider slider) {
        var rect = layout.control(control);
        var theme = ui.theme();
        text(painter, graphics, layout.caption(control), Component.translatable(KEY + control.key(), slider.value()), theme.text());
        painter.styledControl(graphics, Component.empty(), rect.x(), rect.y(), rect.width(), rect.height(),
                UiGlassControls.field(focus == control));
        int left = rect.x() + KNOB_WIDTH;
        int right = rect.x() + rect.width() - KNOB_WIDTH;
        int y = rect.y() + rect.height() / 2;
        graphics.fill(left, y, right, y + TRACK_HEIGHT, theme.panelBorder());
        int knob = left + (int) Math.round((right - left) * slider.fraction());
        graphics.fill(knob - KNOB_WIDTH / 2, rect.y() + 2, knob + KNOB_WIDTH / 2,
                rect.y() + rect.height() - 2, theme.accent());
    }

    private static void text(MinecraftUiRenderer painter, GuiGraphicsExtractor graphics, Rect rect,
            Component label, int color) {
        painter.textLine(graphics, label, rect.x(), rect.y(), rect.width(), color);
    }

    private static Component label(String key) {
        return Component.translatable(KEY + key);
    }

    void press(MouseButtonEvent event) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return;
        }
        pointer.press(event.x(), event.y()).inspect(control -> {
            focus = control;
            select(event.x());
        });
    }

    void drag(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            select(event.x());
        }
    }

    private void select(double x) {
        pointer.slider().inspect(control -> pointer.layout().inspect(layout -> {
            var rect = layout.control(control);
            slider(control).select(x, rect.x() + KNOB_WIDTH, rect.width() - 2 * KNOB_WIDTH);
            changed();
        }));
    }

    boolean release(MouseButtonEvent event) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        select(event.x());
        return pointer.release(event.x(), event.y()).isSomeAnd(this::activate);
    }

    void scroll(double x, double y, double delta) {
        if (Double.isFinite(delta) && delta != 0) {
            pointer.layout().andThen(layout -> layout.hit(x, y)).filter(Control::isSlider).inspect(control -> {
                pointer.cancel();
                focus = control;
                slider(control).step(delta > 0 ? 1 : -1);
                changed();
            });
        }
    }

    boolean key(KeyEvent event, boolean repeat) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            if (repeat) return false;
            pointer.cancel();
            return flush();
        }
        if (pointer.layout().isNone()) {
            return false;
        }
        if (event.isCycleFocus() && !repeat) {
            pointer.cancel();
            focus = focus.cycle(!event.hasShiftDown());
        } else if (focus.isSlider() && (event.key() == InputConstants.KEY_LEFT || event.key() == InputConstants.KEY_RIGHT)) {
            pointer.cancel();
            slider(focus).step(event.key() == InputConstants.KEY_RIGHT ? 1 : -1);
            changed();
        } else if (!repeat && (event.isConfirmation() || event.key() == InputConstants.KEY_SPACE)) {
            pointer.cancel();
            return activate(focus);
        }
        return false;
    }

    private UiSlider slider(Control control) {
        return switch (control) {
            case SCALE -> draft.scale();
            case OPACITY -> draft.opacity();
            case BACKDROP -> draft.backdrop();
            case RESET, CLOSE -> throw new IllegalArgumentException("Control is not a slider");
        };
    }

    private boolean activate(Control control) {
        return switch (control) {
            case SCALE, OPACITY, BACKDROP -> false;
            case RESET -> {
                draft.resetDefaults();
                changed();
                yield false;
            }
            case CLOSE -> flush();
        };
    }

    private void changed() {
        saveFailed = false;
        saveDelay = draft.preview().equals(ui.hudPreferences()) ? 0 : SAVE_IDLE_TICKS;
    }

    /** Do not write a file at each pointer frame; wait until dragging ends. */
    void tick() {
        if (saveDelay > 0 && pointer.slider().isNone() && --saveDelay == 0) flush();
    }

    boolean flush() {
        saveDelay = 0;
        saveFailed = ui.saveHudPreferences(draft.preview()).isErr();
        return !saveFailed;
    }

}
