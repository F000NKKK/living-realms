package io.github.f000nkkk.livingrealms.platform.ui.layout;

/** Pixel-centre raster geometry shared by translucent UI surfaces. */
public final class UiRoundedRect {
    private UiRoundedRect() {}

    public static int radius(int width, int height, int requested) {
        if (width <= 0 || height <= 0 || requested < 0) {
            throw new IllegalArgumentException("Invalid rounded rectangle");
        }
        return Math.min(requested, Math.min(width, height) / 2);
    }

    /** Inset of a top corner row, mirrored for the bottom corner. */
    public static int cornerInset(int radius, int row) {
        if (radius <= 0 || row < 0 || row >= radius) {
            throw new IllegalArgumentException("Invalid rounded corner row");
        }
        double vertical = radius - row - 0.5;
        double horizontal = Math.sqrt((double) radius * radius - vertical * vertical);
        return (int) Math.ceil(radius - horizontal - 0.5);
    }
}
