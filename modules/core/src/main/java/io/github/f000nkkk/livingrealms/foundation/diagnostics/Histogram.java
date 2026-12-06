package io.github.f000nkkk.livingrealms.foundation.diagnostics;

/** Records observations in the unit declared by the owning metric. */
@FunctionalInterface
public interface Histogram {

    void record(long value);
}
