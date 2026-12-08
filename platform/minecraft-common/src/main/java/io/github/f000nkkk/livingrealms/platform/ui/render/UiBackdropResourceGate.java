package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.function.BooleanSupplier;

import static java.util.Objects.requireNonNull;

/** One cached admission verdict per successfully applied shader-resource generation. */
public final class UiBackdropResourceGate {
    private Object generation;
    private boolean admitted;

    /** Identity is intentional: equal-looking tokens do not share validation. */
    public boolean matches(Object current) {
        return current != null && current == generation;
    }

    /** Null denotes missing/unfinished reload; failures are not cached as successful validation. */
    public boolean admit(Object current, BooleanSupplier validate) {
        requireNonNull(validate);
        if (current == null) {
            generation = null;
            admitted = false;
            return false;
        }
        if (!matches(current)) {
            boolean verdict = validate.getAsBoolean();
            generation = current;
            admitted = verdict;
        }
        return admitted;
    }
}
