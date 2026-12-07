package io.github.f000nkkk.livingrealms.platform.ui.layout;

import java.util.concurrent.TimeUnit;

/** Time-based opacity curve; callers supply elapsed monotonic time, not frame counts. */
public final class UiNoticeFade {
    public static final long DURATION_NANOS = TimeUnit.SECONDS.toNanos(2);
    public static final long FADE_IN_NANOS = TimeUnit.MILLISECONDS.toNanos(150);
    public static final long FADE_OUT_NANOS = TimeUnit.MILLISECONDS.toNanos(400);
    private static final int MAX_ALPHA = 255;

    private UiNoticeFade() {}

    public static int alpha(long elapsedNanos) {
        if (elapsedNanos <= 0 || elapsedNanos >= DURATION_NANOS) {
            return 0;
        }
        if (elapsedNanos < FADE_IN_NANOS) {
            return (int) (MAX_ALPHA * elapsedNanos / FADE_IN_NANOS);
        }
        long remaining = DURATION_NANOS - elapsedNanos;
        if (remaining < FADE_OUT_NANOS) {
            return (int) (MAX_ALPHA * remaining / FADE_OUT_NANOS);
        }
        return MAX_ALPHA;
    }
}
