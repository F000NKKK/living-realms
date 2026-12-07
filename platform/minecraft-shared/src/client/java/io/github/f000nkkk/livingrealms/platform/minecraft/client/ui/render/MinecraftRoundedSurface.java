package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiRoundedRect;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static java.util.Objects.requireNonNull;

/** Non-overlapping scanlines preserve uniform alpha within a rounded surface. */
public final class MinecraftRoundedSurface {
    private MinecraftRoundedSurface() {}

    public static void fill(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int requestedRadius, int color) {
        requireNonNull(graphics);
        int radius = UiRoundedRect.radius(width, height, requestedRadius);
        int right = Math.addExact(x, width);
        int bottom = Math.addExact(y, height);
        if (height > 2 * radius) {
            graphics.fill(x, y + radius, right, bottom - radius, color);
        }
        for (int row = 0; row < radius; row++) {
            int inset = UiRoundedRect.cornerInset(radius, row);
            graphics.fill(x + inset, y + row, right - inset, y + row + 1, color);
            graphics.fill(x + inset, bottom - row - 1, right - inset, bottom - row, color);
        }
    }
}
