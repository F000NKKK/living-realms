package io.github.f000nkkk.livingrealms.foundation.messaging.command;

import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.InvalidRevision;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CommandTest {

    private static final UUID COMMAND_ID = new UUID(0, 1);
    private static final UUID ACTOR_ID = new UUID(0, 2);
    private static final NamespacedId SCOPE = new NamespacedId("test", "commands");
    private static final DiagnosticContext DIAGNOSTICS = DiagnosticContext.root(COMMAND_ID, SCOPE);
    private static final CommandContext CONTEXT = new CommandContext(COMMAND_ID, ACTOR_ID,
            DIAGNOSTICS, some(Revision.INITIAL));
    private static final Change REQUEST = new Change(7);
    private static final int TIMEOUT_SECONDS = 5;
    private static final int WORKERS = 4;
    private static final int REQUEST_COUNT = 128;

    private record Change(int value) implements Command<Integer, InvalidRevision> {
    }

    private static final CommandHandler<Change, Integer, InvalidRevision> SUCCESS =
            (command, context) -> ok(command.value());
    private static final AsyncCommandHandler<Change, Integer, InvalidRevision> ASYNC =
            (command, context) -> CompletableFuture.completedFuture(ok(command.value()));

    @Test
    void contextPreservesTrustedIdentityAndOptionalRevision() {
        assertEquals(COMMAND_ID, CONTEXT.commandId());
        assertEquals(ACTOR_ID, CONTEXT.actorId());
        assertSame(DIAGNOSTICS, CONTEXT.diagnostics());
        assertEquals(some(Revision.INITIAL), CONTEXT.expectedRevision());
        assertEquals(none(), new CommandContext(COMMAND_ID, ACTOR_ID, DIAGNOSTICS, none()).expectedRevision());
        assertThrows(NullPointerException.class, () -> new CommandContext(null, ACTOR_ID, DIAGNOSTICS, none()));
        assertThrows(NullPointerException.class, () -> new CommandContext(COMMAND_ID, null, DIAGNOSTICS, none()));
        assertThrows(NullPointerException.class, () -> new CommandContext(COMMAND_ID, ACTOR_ID, null, none()));
        assertThrows(NullPointerException.class, () -> new CommandContext(COMMAND_ID, ACTOR_ID, DIAGNOSTICS, null));
    }

    @Test
    void synchronousInvocationPreservesRequestContextAndFailure() {
        var calls = new AtomicInteger();
        CommandHandler<Change, Integer, InvalidRevision> handler = (command, context) -> {
            assertSame(REQUEST, command);
            assertSame(CONTEXT, context);
            calls.incrementAndGet();
            return err(new InvalidRevision(-1));
        };
        assertEquals(err(new InvalidRevision(-1)), Commands.execute(handler, REQUEST, CONTEXT));
        assertEquals(1, calls.get());
        assertEquals(ok(REQUEST.value()), Commands.execute(SUCCESS, REQUEST, CONTEXT));
    }

    @Test
    void scheduledExecutionIsDeferredAndUsesExplicitLane() {
        var queue = new ArrayDeque<Runnable>();
        var calls = new AtomicInteger();
        CommandHandler<Change, Integer, InvalidRevision> handler = (command, context) -> {
            assertSame(REQUEST, command);
            assertSame(CONTEXT, context);
            calls.incrementAndGet();
            return ok(command.value());
        };
        var result = Commands.submit(handler, REQUEST, CONTEXT, queue::add).stage().toCompletableFuture();
        assertFalse(result.isDone());
        assertEquals(0, calls.get());
        queue.remove().run();
        assertEquals(ok(REQUEST.value()), result.join());
        assertEquals(1, calls.get());
        assertTrue(queue.isEmpty());
    }

    @Test
    void asynchronousHandlerRetainsPendingResultAndContext() {
        var queue = new ArrayDeque<Runnable>();
        var pending = new CompletableFuture<Result<Integer, InvalidRevision>>();
        AsyncCommandHandler<Change, Integer, InvalidRevision> handler = (command, context) -> {
            assertSame(REQUEST, command);
            assertSame(CONTEXT, context);
            return pending;
        };
        var result = Commands.executeAsync(handler, REQUEST, CONTEXT, queue::add).stage().toCompletableFuture();
        assertFalse(result.isDone());
        queue.remove().run();
        assertFalse(result.isDone());
        pending.complete(err(new InvalidRevision(-1)));
        assertEquals(err(new InvalidRevision(-1)), result.join());
        assertTrue(queue.isEmpty());
        assertEquals(ok(REQUEST.value()),
                Commands.executeAsync(ASYNC, REQUEST, CONTEXT, Runnable::run).stage().toCompletableFuture().join());
    }

    @Test
    void guardsEveryInvocationBoundary() {
        assertThrows(NullPointerException.class, () -> Commands.execute(null, REQUEST, CONTEXT));
        assertThrows(NullPointerException.class, () -> Commands.execute(SUCCESS, null, CONTEXT));
        assertThrows(NullPointerException.class, () -> Commands.execute(SUCCESS, REQUEST, null));
        CommandHandler<Change, Integer, InvalidRevision> broken = (command, context) -> null;
        assertThrows(NullPointerException.class, () -> Commands.execute(broken, REQUEST, CONTEXT));
        assertThrows(NullPointerException.class, () -> Commands.submit(null, REQUEST, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Commands.submit(SUCCESS, null, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Commands.submit(SUCCESS, REQUEST, null, Runnable::run));
        assertThrows(NullPointerException.class, () -> Commands.submit(SUCCESS, REQUEST, CONTEXT, null));
        assertThrows(NullPointerException.class, () -> Commands.executeAsync(null, REQUEST, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Commands.executeAsync(ASYNC, null, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Commands.executeAsync(ASYNC, REQUEST, null, Runnable::run));
        assertThrows(NullPointerException.class, () -> Commands.executeAsync(ASYNC, REQUEST, CONTEXT, null));
        AsyncCommandHandler<Change, Integer, InvalidRevision> missing = (command, context) -> null;
        assertThrows(CompletionException.class, () -> Commands.executeAsync(missing, REQUEST, CONTEXT, Runnable::run)
                .stage().toCompletableFuture().join());
    }

    @Test
    void defectsAndRejectedExecutorsAreNotDomainErrors() {
        var defect = new IllegalStateException();
        CommandHandler<Change, Integer, InvalidRevision> broken = (command, context) -> { throw defect; };
        assertSame(defect, assertThrows(IllegalStateException.class,
                () -> Commands.execute(broken, REQUEST, CONTEXT)));
        assertSame(defect, assertThrows(CompletionException.class,
                () -> Commands.submit(broken, REQUEST, CONTEXT, Runnable::run)
                        .stage().toCompletableFuture().join()).getCause());
        assertThrows(RejectedExecutionException.class, () -> Commands.submit(SUCCESS, REQUEST, CONTEXT,
                task -> { throw new RejectedExecutionException(); }));
        assertThrows(CompletionException.class, () -> Commands.executeAsync(ASYNC, REQUEST, CONTEXT,
                task -> { throw new RejectedExecutionException(); }).stage().toCompletableFuture().join());
    }

    @Test
    @Timeout(20)
    void concurrentCallsRetainTheirOwnContext() throws Exception {
        var pool = Executors.newFixedThreadPool(WORKERS);
        try {
            var results = new java.util.ArrayList<CompletableFuture<Result<Integer, InvalidRevision>>>();
            for (int i = 0; i < REQUEST_COUNT; i++) {
                var id = new UUID(0, i);
                var context = new CommandContext(id, ACTOR_ID, DiagnosticContext.root(id, SCOPE), none());
                CommandHandler<Change, Integer, InvalidRevision> handler = (command, received) -> {
                    assertSame(context, received);
                    assertEquals(id, received.diagnostics().correlationId());
                    return ok(command.value());
                };
                results.add(Commands.submit(handler, new Change(i), context, pool).stage().toCompletableFuture());
            }
            for (int i = 0; i < REQUEST_COUNT; i++) {
                assertEquals(ok(i), results.get(i).get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }
}
