package io.github.f000nkkk.livingrealms.platform.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiRoundedSpans;

import static java.util.Objects.requireNonNull;

/** Maps rounded GUI coverage to scene UVs; clipping never stretches the sampled background. */
public final class UiBackdropRegion {
    @FunctionalInterface
    public interface Sink {
        void quad(int left, int top, int right, int bottom, float u0, float u1, float v0, float v1, int argb);
    }

    private static final int WHITE = 0x00FFFFFF;

    private UiBackdropRegion() {}

    /** Coordinates are already in the untransformed GUI viewport, not panel-local coordinates. */
    public static void emit(int x, int y, int width, int height, int radius, int alpha,
            int viewportWidth, int viewportHeight, boolean flipV, Sink sink) {
        requireNonNull(sink);
        if (viewportWidth <= 0 || viewportHeight <= 0 || width <= 0 || height <= 0 || alpha == 0) {
            return;
        }
        if (alpha < 0 || alpha > 255) {
            throw new IllegalArgumentException("Invalid backdrop opacity");
        }
        UiRoundedSpans.emit(x, y, width, height, radius, (alpha << 24) | WHITE, (l,t,r,b,color) -> {
            int left = Math.max(0, l);
            int top = Math.max(0, t);
            int right = Math.min(viewportWidth, r);
            int bottom = Math.min(viewportHeight, b);
            if (left < right && top < bottom) {
                sink.quad(left, top, right, bottom,
                        (float) left / viewportWidth, (float) right / viewportWidth,
                        v(top, viewportHeight, flipV), v(bottom, viewportHeight, flipV), color);
            }
        });
    }

    private static float v(int y, int height, boolean flip) {
        float normalized = (float) y / height;
        return flip ? 1f - normalized : normalized;
    }
}
