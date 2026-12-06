package io.github.f000nkkk.livingrealms.foundation.messaging.command;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.InvalidRevision;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CommandPropertyTest {

    private static final UUID ID = new UUID(0, 1);
    private static final CommandContext CONTEXT = new CommandContext(ID, ID,
            DiagnosticContext.root(ID, new NamespacedId("test", "commands")), none());

    private record Change(int value) implements Command<Integer, InvalidRevision> {
    }

    @Property(tries = 1000, seed = "20261219")
    void synchronousAndAsynchronousInvocationsAgree(@ForAll int value) {
        var request = new Change(value);
        CommandHandler<Change, Integer, InvalidRevision> handler = (command, context) ->
                command.value() < 0 ? err(new InvalidRevision(command.value())) : ok(command.value());
        AsyncCommandHandler<Change, Integer, InvalidRevision> async = (command, context) ->
                CompletableFuture.completedFuture(handler.handle(command, context));
        var expected = Commands.execute(handler, request, CONTEXT);
        assertEquals(expected, Commands.submit(handler, request, CONTEXT, Runnable::run)
                .stage().toCompletableFuture().join());
        assertEquals(expected, Commands.executeAsync(async, request, CONTEXT, Runnable::run)
                .stage().toCompletableFuture().join());
    }
}
