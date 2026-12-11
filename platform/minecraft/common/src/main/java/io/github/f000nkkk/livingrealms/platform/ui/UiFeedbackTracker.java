package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One client-thread feedback slot; its owner validates the subscription before delivery. */
public final class UiFeedbackTracker {

    private Option<UUID> pending = none();
    private Option<UiActionFeedback> feedback = none();

    /** A new submitted intent supersedes the previous result, including late replies. */
    public void begin(UUID ticket) {
        pending = some(requireNonNull(ticket));
        feedback = none();
    }

    /** Accept at most one matching result; an unrelated refresh cannot confirm an action. */
    public boolean accept(UiActionFeedback result) {
        requireNonNull(result);
        if (!pending.isSomeAnd(result.ticket()::equals)) {
            return false;
        }
        pending = none();
        feedback = some(result);
        return true;
    }

    public Option<UiActionFeedback> feedback() {
        return feedback;
    }

    /** Close, context loss or failed transport invalidates the slot. */
    public void clear() {
        pending = none();
        feedback = none();
    }
}
