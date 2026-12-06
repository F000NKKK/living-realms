package io.github.f000nkkk.livingrealms.foundation.diagnostics;


import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

public enum NoOpMetrics implements Metrics {
    INSTANCE;

    private static final Counter COUNTER = amount -> { };
    private static final Gauge GAUGE = value -> { };
    private static final Histogram HISTOGRAM = value -> { };

    @Override
    public Counter counter(NamespacedId name) {
        requireNonNull(name);
        return COUNTER;
    }

    @Override
    public Gauge gauge(NamespacedId name) {
        requireNonNull(name);
        return GAUGE;
    }

    @Override
    public Histogram histogram(NamespacedId name) {
        requireNonNull(name);
        return HISTOGRAM;
    }
}
