package io.github.f000nkkk.livingrealms.foundation.messaging.command;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

/** Immutable request to change application state; R is the committed outcome or an explicit job receipt. */
public interface Command<R, E extends StructuredError> {
}
