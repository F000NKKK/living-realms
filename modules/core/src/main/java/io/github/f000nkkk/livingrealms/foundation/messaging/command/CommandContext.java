package io.github.f000nkkk.livingrealms.foundation.messaging.command;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

/** Trusted context supplied by the application boundary, never decoded directly from client claims. */
public record CommandContext(UUID commandId, UUID actorId, DiagnosticContext diagnostics,
                             Option<Revision> expectedRevision) {

    public CommandContext {
        requireNonNull(commandId);
        requireNonNull(actorId);
        requireNonNull(diagnostics);
        requireNonNull(expectedRevision);
    }
}
