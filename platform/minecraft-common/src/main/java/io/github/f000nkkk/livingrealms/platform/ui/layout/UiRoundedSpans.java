package io.github.f000nkkk.livingrealms.platform.ui.layout;

import static java.util.Objects.requireNonNull;

/** Nonoverlapping straight-alpha rectangles for flat and textured rounded surfaces. */
public final class UiRoundedSpans {
    @FunctionalInterface
    public interface Sink {
        void fill(int left, int top, int right, int bottom, int argb);
    }

    private UiRoundedSpans() {}

    public static void emit(int x, int y, int width, int height, int requestedRadius, int color, Sink sink) {
        requireNonNull(sink);
        int radius = UiRoundedRect.radius(width, height, requestedRadius);
        if ((color >>> 24) == 0) {
            return;
        }
        int right = Math.addExact(x, width);
        int bottom = Math.addExact(y, height);
        if (height > 2 * radius) {
            sink.fill(x, y + radius, right, bottom - radius, color);
        }
        for (int row = 0; row < radius; row++) {
            int inset = radius <= UiCornerCoverage.MAX_RADIUS
                    ? edges(sink, x, y, right, bottom, radius, row, color)
                    : UiRoundedRect.cornerInset(radius, row);
            if (width > 2 * inset) {
                sink.fill(x + inset, y + row, right - inset, y + row + 1, color);
                sink.fill(x + inset, bottom - row - 1, right - inset, bottom - row, color);
            }
        }
    }

    private static int edges(Sink sink, int x, int y, int right, int bottom, int radius, int row, int color) {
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
            sink.fill(left, top, left + 1, top + 1, edge);
            sink.fill(mirrored, top, mirrored + 1, top + 1, edge);
            sink.fill(left, lower, left + 1, lower + 1, edge);
            sink.fill(mirrored, lower, mirrored + 1, lower + 1, edge);
        }
        return column;
    }
}
