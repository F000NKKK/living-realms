package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiLineScroll;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import static java.util.Objects.requireNonNull;

/** Read-only wrapped text viewport, independent of feature actions and network sessions. */
public final class MinecraftTextReader {

    private final Font font;
    private final UiLineScroll scroll = new UiLineScroll();
    private List<Component> source = List.of();
    private List<FormattedCharSequence> wrapped = List.of();
    private int width;

    public MinecraftTextReader(Font font) {
        this.font = requireNonNull(font);
    }

    /** Rewrap only when the text or available width changes. */
    public void update(List<Component> lines, int width, int rows) {
        requireNonNull(lines);
        if (width <= 0 || rows < 0) {
            throw new IllegalArgumentException("Invalid reader viewport");
        }
        if (this.width != width || !source.equals(lines)) {
            var next = new ArrayList<FormattedCharSequence>();
            for (var line : lines) {
                next.addAll(font.split(line, width));
            }
            source = List.copyOf(lines);
            wrapped = List.copyOf(next);
            this.width = width;
        }
        scroll.update(wrapped.size(), rows);
    }

    public void scrollBy(int rows) {
        scroll.scrollBy(rows);
    }

    public void paint(GuiGraphicsExtractor graphics, int x, int y, int lineHeight, int color) {
        requireNonNull(graphics);
        if (lineHeight < font.lineHeight) {
            throw new IllegalArgumentException("Reader line height is too small");
        }
        for (int row = scroll.first(); row < scroll.end(); row++) {
            graphics.text(font, wrapped.get(row), x, y + (row - scroll.first()) * lineHeight, color, false);
        }
    }

    public int firstVisibleLine() {
        return wrapped.isEmpty() || scroll.first() == scroll.end() ? 0 : scroll.first() + 1;
    }

    public int lastVisibleLine() {
        return scroll.end();
    }

    public int lineCount() {
        return wrapped.size();
    }
}
