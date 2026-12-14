package io.github.f000nkkk.livingrealms.platform.runtime;

import java.time.Duration;

/** Fixed-size, thread-safe warning budget, independent of debug configuration. */
public final class DiagnosticRateLimit {
    public enum Source { AUTOSAVE, STEP, EXPERIENCE, LESSON, SCAFFOLD, RETREAT, CLEANUP, SUPPLY, ROUTE }

    private static final long INTERVAL = Duration.ofMinutes(1).toNanos();
    private final long[] last = new long[Source.values().length];
    private final boolean[] seen = new boolean[last.length];

    public boolean allow(Source source) {
        return allow(source, System.nanoTime());
    }

    synchronized boolean allow(Source source, long now) {
        int i = source.ordinal();
        if (seen[i] && now - last[i] < INTERVAL) return false;
        last[i] = now;
        seen[i] = true;
        return true;
    }
}
