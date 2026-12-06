package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Trusted read context. An absent minimum revision means no read-your-writes constraint. */
public record QueryContext(UUID queryId, UUID actorId, DiagnosticContext diagnostics,
                           Option<Revision> minimumRevision, PageLimit limit) {

    public QueryContext {
        requireNonNull(queryId);
        requireNonNull(actorId);
        requireNonNull(diagnostics);
        requireNonNull(minimumRevision);
        requireNonNull(limit);
    }
    /** Actual and minimum revisions must belong to the same snapshot owner. */
    public Result<Unit, SnapshotTooOld> validateRevision(Revision actual) {
        requireNonNull(actual);
        return minimumRevision.match(
                minimum -> actual.compareTo(minimum) < 0 ? err(new SnapshotTooOld(minimum, actual)) : ok(),
                () -> ok());
    }
}
