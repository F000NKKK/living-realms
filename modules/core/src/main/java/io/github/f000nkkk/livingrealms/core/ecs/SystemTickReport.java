package io.github.f000nkkk.livingrealms.core.ecs;

import static java.util.Objects.requireNonNull;

/** Completed system count and structural playback outcomes for a successful tick. */
public record SystemTickReport(int systemsCompleted, StructuralCommandReport structural) {

    public SystemTickReport {
        requireNonNull(structural);
        if (systemsCompleted < 0) {
            throw new IllegalArgumentException("Negative completed system count");
        }
    }
}
