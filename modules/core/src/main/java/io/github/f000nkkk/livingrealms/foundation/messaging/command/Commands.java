package io.github.f000nkkk.livingrealms.foundation.messaging.command;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import io.github.f000nkkk.livingrealms.foundation.async.AsyncResult;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Direct typed invocation. No global bus, implicit executor or automatic retry. */
public final class Commands {

    private Commands() {
    }

    public static <C extends Command<R, E>, R, E extends StructuredError> Result<R, E> execute(
            CommandHandler<C, R, E> handler, C command, CommandContext context) {
        requireNonNull(handler);
        requireNonNull(command);
        requireNonNull(context);
        return requireNonNull(handler.handle(command, context));
    }

    /** The caller must select an executor appropriate for the handler's state ownership. */
    public static <C extends Command<R, E>, R, E extends StructuredError> AsyncResult<R, E> submit(
            CommandHandler<C, R, E> handler, C command, CommandContext context, Executor executor) {
        requireNonNull(handler);
        requireNonNull(command);
        requireNonNull(context);
        requireNonNull(executor);
        return AsyncResult.from(CompletableFuture.supplyAsync(() -> execute(handler, command, context), executor));
    }

    /** Initiates the asynchronous handler on the supplied lane, then observes its completion. */
    public static <C extends Command<R, E>, R, E extends StructuredError> AsyncResult<R, E> executeAsync(
            AsyncCommandHandler<C, R, E> handler, C command, CommandContext context, Executor executor) {
        requireNonNull(handler);
        requireNonNull(command);
        requireNonNull(context);
        requireNonNull(executor);
        return AsyncResult.from(CompletableFuture.completedFuture(command)
                .thenComposeAsync(value -> requireNonNull(handler.handle(value, context)), executor));
    }
}
