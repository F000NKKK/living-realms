package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Metric names must be bounded by registered instrumentation, not entity identifiers. */
public interface Metrics {

    Counter counter(NamespacedId name);

    Gauge gauge(NamespacedId name);

    Histogram histogram(NamespacedId name);
}
