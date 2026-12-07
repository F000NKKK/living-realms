package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Result of one previously submitted UI intent, not an assertion about later snapshots. */
public record UiActionFeedback(UUID ticket, Outcome outcome) {

    public enum Outcome {
        ACCEPTED, REJECTED, STALE, FAILED
    }

    public UiActionFeedback {
        requireNonNull(ticket);
        requireNonNull(outcome);
    }
}
