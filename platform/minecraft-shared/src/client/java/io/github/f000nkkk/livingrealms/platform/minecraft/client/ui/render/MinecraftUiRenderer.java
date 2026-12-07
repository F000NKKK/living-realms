package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import java.util.function.Function;

import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiTheme;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiActionGrid;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;

import static java.util.Objects.requireNonNull;

/** Shared client-only GUI extraction; the feature supplies localized labels and input state. */
public final class MinecraftUiRenderer {

    private static final String ELLIPSIS = "\u2026";

    private final Font font;
    private final UiTheme theme;

    public MinecraftUiRenderer(Font font, UiTheme theme) {
        this.font = requireNonNull(font);
        this.theme = requireNonNull(theme);
    }

    /** Paint a rectangular panel. Empty bounds deliberately produce no geometry. */
    public void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        framed(graphics, x, y, width, height, theme.panelBackground(), theme.panelBorder());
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

    private void framed(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int background, int border) {
        requireNonNull(graphics);
        if (width <= 0 || height <= 0) {
            return;
        }
        int right = Math.addExact(x, width);
        int bottom = Math.addExact(y, height);
        int inset = theme.metrics().borderWidth();
        graphics.fill(x, y, right, bottom, border);
        if (2L * inset < width && 2L * inset < height) {
            graphics.fill(x + inset, y + inset, right - inset, bottom - inset, background);
        }
    }

    private void centeredLabel(GuiGraphicsExtractor graphics, Component label, int x, int y,
            int width, int height, int color) {
        long inset = (long) theme.metrics().borderWidth() + theme.metrics().textPadding();
        long available = width - 2L * inset;
        if (available <= 0 || height < font.lineHeight) {
            return;
        }
        int maxWidth = (int) available;
        FormattedText fitted = label;
        if (font.width(label) > maxWidth) {
            int markerWidth = font.width(ELLIPSIS);
            if (markerWidth > maxWidth) {
                return;
            }
            fitted = FormattedText.composite(font.substrByWidth(label, maxWidth - markerWidth),
                    FormattedText.of(ELLIPSIS));
        }
        var visual = Language.getInstance().getVisualOrder(fitted);
        int textX = x + (width - font.width(visual)) / 2;
        int textY = y + (height - font.lineHeight) / 2;
        graphics.text(font, visual, textX, textY, color, false);
    }
}
