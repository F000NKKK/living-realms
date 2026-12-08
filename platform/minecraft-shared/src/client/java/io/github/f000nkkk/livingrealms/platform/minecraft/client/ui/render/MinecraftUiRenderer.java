package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import java.util.List;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiScrollThumb;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiDropdownIndicator;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiTheme;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferences;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonStyle;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiActionGrid;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiTextMeasurements;
import net.minecraft.client.gui.Font;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Shared client-only GUI extraction; the feature supplies localized labels and input state. */
public final class MinecraftUiRenderer {

    private static final int CONTROL_RADIUS = 6;
    private static final UiHudPreferences SCREEN_GLASS = new UiHudPreferences(1.0f, 0.48f);
    private static final UiHudPreferences POPUP_GLASS = new UiHudPreferences(1.0f, 0.88f);
    private static final int SELECTION_COLOR = 0x805B9ADD;
    private static final int CARET_WIDTH = 1;
    private static final String ELLIPSIS = "\u2026";

    private final Font font;
    private final UiTheme theme;

    public MinecraftUiRenderer(Font font, UiTheme theme) {
        this.font = requireNonNull(font);
        this.theme = requireNonNull(theme);
    }

    /** Paint a rectangular panel. Empty bounds deliberately produce no geometry. */
    public void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        if (MinecraftBackdropFrame.ENABLED) {
            // Isolate texture markers below the panel tint and text, even when batching reorders elements.
            graphics.nextStratum();
            MinecraftBackdropComposite.request(graphics,
                    Minecraft.getInstance().gameRenderer.gameRenderState().guiRenderState, x, y, width, height);
            graphics.nextStratum();
        }
        MinecraftGlassSurface.paint(graphics, x, y, width, height, SCREEN_GLASS);
    }

    /** Exclusive popup stratum; never invoke Minecraft's full-frame menu blur. */
    public void popupPanel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        graphics.nextStratum();
        if (MinecraftBackdropFrame.ENABLED) {
            MinecraftBackdropComposite.request(graphics,
                    Minecraft.getInstance().gameRenderer.gameRenderState().guiRenderState, x, y, width, height);
            graphics.nextStratum();
        }
        MinecraftGlassSurface.paint(graphics, x, y, width, height, POPUP_GLASS);
    }

    /** Extract visible buttons only. The scissor also clips partially visible rows. */
    public <A extends UiAction> void actionGrid(GuiGraphicsExtractor graphics, UiActionGrid<A> input,
            int x, int y, int viewportWidth, int viewportHeight, Function<A, Component> label) {
        requireNonNull(graphics);
        requireNonNull(input);
        requireNonNull(label);
        if (viewportWidth <= 0 || viewportHeight <= 0) {
            return;
        }
        graphics.enableScissor(x, y, Math.addExact(x, viewportWidth), Math.addExact(y, viewportHeight));
        try {
            var actions = input.actions();
            for (int index = 0; index < actions.size(); index++) {
                var cell = input.layout().cell(index, input.scroll());
                if (cell.y() >= viewportHeight) {
                    break;
                }
                if ((long) cell.y() + cell.height() <= 0) {
                    continue;
                }
                var style = theme.buttons().style(input.visualState(index));
                int left = Math.addExact(x, cell.x());
                int top = Math.addExact(y, cell.y());
                framed(graphics, left, top, cell.width(), cell.height(), style.background(), style.border());
                centeredLabel(graphics, requireNonNull(label.apply(actions.get(index))),
                        left, top, cell.width(), cell.height(), style.text());
            }
        } finally {
            graphics.disableScissor();
        }
    }

    /** Draw the scroll track outside the action viewport using the shared thumb geometry. */
    public void scrollIndicator(GuiGraphicsExtractor graphics, int x, int y, int width,
            UiActionGrid<?> input) {
        requireNonNull(graphics);
        requireNonNull(input);
        if (width <= 0) {
            return;
        }
        var layout = input.layout();
        UiScrollThumb.calculate(layout.viewportHeight(), layout.contentHeight(), input.scroll(),
                UiScrollThumb.MINIMUM_HEIGHT).inspect(thumb -> {
                    int right = Math.addExact(x, width);
                    graphics.fill(x, y, right, Math.addExact(y, layout.viewportHeight()), theme.panelBorder());
                    int top = Math.addExact(y, thumb.offset());
                    graphics.fill(x, top, right, Math.addExact(top, thumb.height()), theme.accent());
                });
    }

    /** Request a full localized tooltip outside the grid's clipping scope. */
    public void tooltip(GuiGraphicsExtractor graphics, List<Component> lines, int mouseX, int mouseY) {
        requireNonNull(graphics);
        if (!requireNonNull(lines).isEmpty()) {
            graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
        }
    }

    private void framed(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int background, int border) {
        requireNonNull(graphics);
        if (width <= 0 || height <= 0) {
            return;
        }
        int inset = theme.metrics().borderWidth();
        MinecraftRoundedSurface.fill(graphics, x, y, width, height, CONTROL_RADIUS, border);
        if (2L * inset < width && 2L * inset < height) {
            MinecraftRoundedSurface.fill(graphics, x + inset, y + inset, width - 2 * inset,
                    height - 2 * inset, Math.max(0, CONTROL_RADIUS - inset), background);
        }
    }

    /** Extract one left-aligned line with the same measured truncation as button labels. */
    public void textLine(GuiGraphicsExtractor graphics, Component text, int x, int y, int width, int color) {
        fittedText(requireNonNull(text), width).inspect(visual ->
                graphics.text(font, visual, x, y, color, false));
    }

    /** Shared rounded control used by parameter forms as well as action grids. */
    public void control(GuiGraphicsExtractor graphics, Component label, int x, int y, int width,
            int height, boolean active) {
        styledControl(graphics, label, x, y, width, height,
                io.github.f000nkkk.livingrealms.platform.ui.theme.UiGlassControls.field(active));
    }

    /** Explicit visual role for parameter controls, rather than a boolean that conflates focus and enablement. */
    public void styledControl(GuiGraphicsExtractor graphics, Component label, int x, int y, int width,
            int height, UiButtonStyle style) {
        framed(graphics, x, y, width, height, style.background(), style.border());
        centeredLabel(graphics, label, x, y, width, height, style.text());
    }

    /** Separate rasterized indicator: independent of the font, glyph coverage and localization. */
    public void dropdownControl(GuiGraphicsExtractor graphics, Component label, int x, int y, int width,
            int height, UiButtonStyle style) {
        framed(graphics, x, y, width, height, style.background(), style.border());
        var metrics = theme.metrics();
        int inset = metrics.borderWidth() + metrics.textPadding();
        UiDropdownIndicator.fit(width, height, inset).match(indicator -> {
            centeredLabel(graphics, label, x, y, indicator.labelWidth(), height, style.text());
            for (int row = 0; row < UiDropdownIndicator.HEIGHT; row++) {
                int half = UiDropdownIndicator.HEIGHT - 1 - row;
                int left = x + indicator.centerX() - half;
                int top = y + indicator.top() + row;
                graphics.fill(left, top, left + 2 * half + 1, top + 1, style.text());
            }
            return true;
        }, () -> {
            centeredLabel(graphics, label, x, y, width, height, style.text());
            return false;
        });
    }

    /** Numeric/text field surface with separately drawn caret and selection; no fake glyph in the value. */
    public void textField(GuiGraphicsExtractor graphics, UiTextMeasurements measured, int x, int y, int width, int height,
            boolean focused, int caret, int selectionStart, int selectionEnd) {
        var style = io.github.f000nkkk.livingrealms.platform.ui.theme.UiGlassControls.field(focused);
        framed(graphics, x, y, width, height, style.background(), style.border());
        int inset = theme.metrics().borderWidth();
        String value = measured.text();
        int left = measured.left(x, width);
        int top = y + (height - font.lineHeight) / 2;
        graphics.enableScissor(x + inset, y + inset, x + width - inset, y + height - inset);
        try {
            if (focused && selectionStart < selectionEnd) {
                int start = left + measured.prefixWidth(selectionStart);
                int end = left + measured.prefixWidth(selectionEnd);
                graphics.fill(start, top - 1, end, top + font.lineHeight + 1, SELECTION_COLOR);
            }
            if (value.isEmpty() && !focused) {
                centeredLabel(graphics, Component.literal("—"), x, y, width, height, theme.mutedText());
            } else {
                graphics.text(font, value, left, top, style.text(), false);
            }
            if (focused) {
                int caretX = left + measured.prefixWidth(caret);
                graphics.fill(caretX, top, caretX + CARET_WIDTH, top + font.lineHeight, theme.accent());
            }
        } finally {
            graphics.disableScissor();
        }
    }

    private void centeredLabel(GuiGraphicsExtractor graphics, Component label, int x, int y,
            int width, int height, int color) {
        long inset = (long) theme.metrics().borderWidth() + theme.metrics().textPadding();
        long available = width - 2L * inset;
        if (available <= 0 || height < font.lineHeight) {
            return;
        }
        fittedText(label, (int) available).inspect(visual -> {
            int textX = x + (width - font.width(visual)) / 2;
            int textY = y + (height - font.lineHeight) / 2;
            graphics.text(font, visual, textX, textY, color, false);
        });
    }

    private Option<FormattedCharSequence> fittedText(Component label, int maxWidth) {
        if (maxWidth <= 0) {
            return none();
        }
        FormattedText fitted = label;
        if (font.width(label) > maxWidth) {
            int markerWidth = font.width(ELLIPSIS);
            if (markerWidth > maxWidth) {
                return none();
            }
            fitted = FormattedText.composite(font.substrByWidth(label, maxWidth - markerWidth),
                    FormattedText.of(ELLIPSIS));
        }
        return some(Language.getInstance().getVisualOrder(fitted));
    }
}
