package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiRoundedRect;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiCornerCoverage;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static java.util.Objects.requireNonNull;

/** Non-overlapping scanlines preserve uniform alpha within a rounded surface. */
public final class MinecraftRoundedSurface {
    private MinecraftRoundedSurface() {}

    public static void fill(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int requestedRadius, int color) {
        requireNonNull(graphics);
        int radius = UiRoundedRect.radius(width, height, requestedRadius);
        if ((color >>> 24) == 0) {
            return;
        }
        int right = Math.addExact(x, width);
        int bottom = Math.addExact(y, height);
        if (height > 2 * radius) {
            graphics.fill(x, y + radius, right, bottom - radius, color);
        }
        for (int row = 0; row < radius; row++) {
            int inset = radius <= UiCornerCoverage.MAX_RADIUS
                    ? paintCornerEdges(graphics, x, y, right, bottom, radius, row, color)
                    : UiRoundedRect.cornerInset(radius, row);
            if (width > 2 * inset) {
                graphics.fill(x + inset, y + row, right - inset, y + row + 1, color);
                graphics.fill(x + inset, bottom - row - 1, right - inset, bottom - row, color);
            }
        }
    }

    /** Return the first fully covered column; partial pixels are emitted once and mirrored. */
    private static int paintCornerEdges(GuiGraphicsExtractor graphics, int x, int y, int right,
            int bottom, int radius, int row, int color) {
        long packed = UiCornerCoverage.row(radius, row);
        int column = 0;
        for (; column < radius; column++) {
            int samples = UiCornerCoverage.samples(packed, column);
            if (samples == UiCornerCoverage.SAMPLES) {
                break;
            }
            int edge = UiCornerCoverage.color(color, samples);
            if ((edge >>> 24) == 0) {
                continue;
            }
            int left = x + column;
            int mirrored = right - column - 1;
            int top = y + row;
            int lower = bottom - row - 1;
            graphics.fill(left, top, left + 1, top + 1, edge);
            graphics.fill(mirrored, top, mirrored + 1, top + 1, edge);
            graphics.fill(left, lower, left + 1, lower + 1, edge);
            graphics.fill(mirrored, lower, mirrored + 1, lower + 1, edge);
        }
        return column;
    }
}
