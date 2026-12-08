package io.github.f000nkkk.livingrealms.platform.ui.layout;

/**
 * Fixed, immutable corner coverage lookup for the built-in glass theme.
 * Four-by-four subpixel samples, five bits per column, no per-frame allocation.
 * The 45 packed rows occupy 360 payload bytes and are shared by every panel.
 */
public final class UiCornerCoverage {
    public static final int MAX_RADIUS = 9;
    public static final int SAMPLES = 16;
    private static final int SUBPIXELS = 4;
    private static final int BITS_PER_COLUMN = 5;
    private static final long COVERAGE_MASK = (1L << BITS_PER_COLUMN) - 1;
    private static final int ALPHA_SHIFT = 24;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final long[] ROWS = build();

    private UiCornerCoverage() {}

    public static long row(int radius, int row) {
        if (radius <= 0 || radius > MAX_RADIUS || row < 0 || row >= radius) {
            throw new IllegalArgumentException("Invalid coverage row");
        }
        return ROWS[offset(radius) + row];
    }

    /** Column must be within the selected corner radius (trusted raster loop). */
    public static int samples(long row, int column) {
        return (int) ((row >>> (column * BITS_PER_COLUMN)) & COVERAGE_MASK);
    }

    /** Scale straight ARGB alpha by coverage without changing RGB or compositing twice. */
    public static int color(int argb, int samples) {
        int alpha = argb >>> ALPHA_SHIFT;
        int covered = (alpha * samples + SAMPLES / 2) / SAMPLES;
        return (argb & RGB_MASK) | (covered << ALPHA_SHIFT);
    }

    private static int offset(int radius) {
        return radius * (radius - 1) / 2;
    }

    private static long[] build() {
        var rows = new long[offset(MAX_RADIUS + 1)];
        for (int radius = 1; radius <= MAX_RADIUS; radius++) {
            // Integer coordinates with eight units per pixel, sample centers at 1,3,5,7.
            int center = 2 * SUBPIXELS * radius;
            int radiusSquared = center * center;
            for (int row = 0; row < radius; row++) {
                long packed = 0;
                for (int column = 0; column < radius; column++) {
                    int count = 0;
                    for (int sy = 0; sy < SUBPIXELS; sy++) {
                        int dy = center - (2 * SUBPIXELS * row + 2 * sy + 1);
                        for (int sx = 0; sx < SUBPIXELS; sx++) {
                            int dx = center - (2 * SUBPIXELS * column + 2 * sx + 1);
                            if (dx * dx + dy * dy <= radiusSquared) {
                                count++;
                            }
                        }
                    }
                    packed |= (long) count << (column * BITS_PER_COLUMN);
                }
                rows[offset(radius) + row] = packed;
            }
        }
        return rows;
    }
}
