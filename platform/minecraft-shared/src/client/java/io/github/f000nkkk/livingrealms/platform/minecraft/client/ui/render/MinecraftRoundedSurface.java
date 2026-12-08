package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiRoundedSpans;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static java.util.Objects.requireNonNull;

/** Flat and textured surfaces use the same nonoverlapping coverage geometry. */
public final class MinecraftRoundedSurface {
    private MinecraftRoundedSurface() {}

    public static void fill(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int requestedRadius, int color) {
        requireNonNull(graphics);
        UiRoundedSpans.emit(x, y, width, height, requestedRadius, color, graphics::fill);
    }
}
