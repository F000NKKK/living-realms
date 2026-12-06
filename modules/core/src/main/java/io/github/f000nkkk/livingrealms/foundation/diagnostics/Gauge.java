package io.github.f000nkkk.livingrealms.foundation.diagnostics;

/** Records a current value, rather than a cumulative count. */
@FunctionalInterface
public interface Gauge {

    void set(long value);
}
