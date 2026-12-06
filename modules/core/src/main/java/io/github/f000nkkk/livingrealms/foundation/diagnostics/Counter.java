package io.github.f000nkkk.livingrealms.foundation.diagnostics;

/** Counter port for nonnegative increments; implementations own aggregation. */
@FunctionalInterface
public interface Counter {

    void add(long amount);

    default void increment() {
        add(1);
    }
}
