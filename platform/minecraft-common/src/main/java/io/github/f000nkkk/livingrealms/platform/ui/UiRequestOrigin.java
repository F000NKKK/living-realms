package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.function.BooleanSupplier;

import static java.util.Objects.requireNonNull;

/** Owner-thread preflight for an independently captured transport connection. */
public final class UiRequestOrigin {
    private UiRequestOrigin() {}

    /** Never consult connection liveness for a missing or mismatched packet origin. */
    public static <C> boolean admits(C origin, C current, BooleanSupplier connected) {
        requireNonNull(connected);
        return UiPeerReadiness.isCurrent(origin, current) && connected.getAsBoolean();
    }
}
