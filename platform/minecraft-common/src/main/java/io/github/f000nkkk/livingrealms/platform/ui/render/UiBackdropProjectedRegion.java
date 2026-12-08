package io.github.f000nkkk.livingrealms.platform.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiRoundedSpans;

import static java.util.Objects.requireNonNull;

/**
 * Rounded local-space spans with screen-space sampling and conservative clipped bounds.
 * Keep the original local vertices and pose: rounding them independently would introduce
 * gaps and mismatched corners at fractional GUI scales.
 */
public final class UiBackdropProjectedRegion {
    @FunctionalInterface
    public interface Sink {
        void quad(int left, int top, int right, int bottom, int boundLeft, int boundTop,
                int boundRight, int boundBottom, float u0, float u1, float v0, float v1, int argb);
    }

    private static final int WHITE = 0x00FFFFFF;
    private static final int MAX_ALPHA = 255;
    private static final int ALPHA_SHIFT = 24;

    private UiBackdropProjectedRegion() {}

    /** Initially only upright, uniform downscaling/translation used by the Wand UI is admitted. */
    public static boolean supported(float m00, float m01, float m10, float m11, float m20, float m21) {
        return m00 > 0f && m00 <= 1f && m11 == m00 && m01 == 0f && m10 == 0f
                && Float.isFinite(m20) && Float.isFinite(m21);
    }

    /**
     * UVs are deliberately computed from the original projected vertices, including
     * those outside the viewport. The adapter clips with a screen-space scissor;
     * clipping only UVs would stretch the sampled scene.
     */
    public static void emit(int x, int y, int width, int height, int radius, int alpha,
            int viewportWidth, int viewportHeight, float scale, float translateX, float translateY, Sink sink) {
        requireNonNull(sink);
        if (!supported(scale, 0f, 0f, scale, translateX, translateY)
                || viewportWidth <= 0 || viewportHeight <= 0 || width <= 0 || height <= 0 || alpha == 0) {
            return;
        }
        if (alpha < 0 || alpha > MAX_ALPHA) {
            throw new IllegalArgumentException("Invalid backdrop opacity");
        }
        UiRoundedSpans.emit(x, y, width, height, radius, (alpha << ALPHA_SHIFT) | WHITE,
                (l,t,r,b,color) -> {
                    float left = l * scale + translateX;
                    float top = t * scale + translateY;
                    float right = r * scale + translateX;
                    float bottom = b * scale + translateY;
                    if (!(left < right && top < bottom)) {
                        return;
                    }
                    int boundLeft = (int) Math.clamp(Math.floor(left), 0, viewportWidth);
                    int boundTop = (int) Math.clamp(Math.floor(top), 0, viewportHeight);
                    int boundRight = (int) Math.clamp(Math.ceil(right), 0, viewportWidth);
                    int boundBottom = (int) Math.clamp(Math.ceil(bottom), 0, viewportHeight);
                    if (boundLeft < boundRight && boundTop < boundBottom) {
                        sink.quad(l,t,r,b,boundLeft,boundTop,boundRight,boundBottom,
                                left / viewportWidth, right / viewportWidth,
                                top / viewportHeight, bottom / viewportHeight, color);
                    }
                });
    }
}
