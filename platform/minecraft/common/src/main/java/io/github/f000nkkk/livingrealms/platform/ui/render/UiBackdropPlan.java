package io.github.f000nkkk.livingrealms.platform.ui.render;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Color-only RGBA8 scene copy plus two half-resolution filtering attachments. */
public record UiBackdropPlan(int width, int height) {
    public static final int MAX_AXIS = 8192;
    public static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int BYTES_PER_PIXEL = 4;
    private static final int FILTER_TARGETS = 2;

    public UiBackdropPlan {
        if (!valid(width, height)) {
            throw new IllegalArgumentException("Invalid backdrop target dimensions");
        }
    }

    /** Untrusted window sizes and unsupported capacities deliberately fall back to ordinary glass. */
    public static Option<UiBackdropPlan> fit(int width, int height) {
        return valid(width, height) ? some(new UiBackdropPlan(width, height)) : none();
    }

    private static boolean valid(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_AXIS && height <= MAX_AXIS
                && bytes(width, height) <= MAX_BYTES;
    }

    private static int half(int axis) {
        return (axis + 1) / 2;
    }

    public int filterWidth() { return half(width); }
    public int filterHeight() { return half(height); }

    public long bytes() { return bytes(width, height); }

    private static long bytes(int width, int height) {
        return BYTES_PER_PIXEL * ((long) width * height
                + FILTER_TARGETS * (long) half(width) * half(height));
    }
}
