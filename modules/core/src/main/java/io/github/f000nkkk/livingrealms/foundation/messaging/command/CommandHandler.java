package io.github.f000nkkk.livingrealms.foundation.messaging.command;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

/** Handler owns validation, authorization and state change semantics. */
@FunctionalInterface
public interface CommandHandler<C extends Command<R, E>, R, E extends StructuredError> {

    Result<R, E> handle(C command, CommandContext context);
}
