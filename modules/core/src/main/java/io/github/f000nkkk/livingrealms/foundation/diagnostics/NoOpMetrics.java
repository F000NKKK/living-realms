package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

public enum NoOpMetrics implements Metrics {
    INSTANCE;

    private static final Counter COUNTER = amount -> { };
    private static final Gauge GAUGE = value -> { };
    private static final Histogram HISTOGRAM = value -> { };

    @Override
    public Counter counter(NamespacedId name) {
        Objects.requireNonNull(name, "name");
        return COUNTER;
    }

    @Override
    public Gauge gauge(NamespacedId name) {
        Objects.requireNonNull(name, "name");
        return GAUGE;
    }

    @Override
    public Histogram histogram(NamespacedId name) {
        Objects.requireNonNull(name, "name");
        return HISTOGRAM;
    }
}
