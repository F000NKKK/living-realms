package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.ArrayDeque;
import java.util.function.Supplier;

import static java.util.Objects.requireNonNull;

/**
 * Owner-confined heap reuse for reference-bearing UI records.
 * Each caller admits at most its configured capacity before acquiring a record.
 * The caller clears references before returning a record exactly once.
 * Thus the number of active plus free records never exceeds peak admitted occupancy.
 */
final class UiEntryPool<T> {

    private final ArrayDeque<T> free = new ArrayDeque<>();
    private final Supplier<T> factory;

    UiEntryPool(Supplier<T> factory) {
        this.factory = requireNonNull(factory);
    }

    T acquire() {
        var entry = free.pollFirst();
        return entry == null ? factory.get() : entry;
    }

    void release(T entry) {
        free.addFirst(requireNonNull(entry));
    }
}
