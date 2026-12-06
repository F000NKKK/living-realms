package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Explicit immutable operation context. Never depends on a thread local. */
public record DiagnosticContext(UUID correlationId, UUID operationId,
                                Option<UUID> parentOperationId, NamespacedId scope) {

    public DiagnosticContext {
        requireNonNull(correlationId);
        requireNonNull(operationId);
        requireNonNull(parentOperationId);
        requireNonNull(scope);
    }

    public static DiagnosticContext root(UUID operationId, NamespacedId scope) {
        return new DiagnosticContext(operationId, operationId, none(), scope);
    }

    public DiagnosticContext child(UUID childId, NamespacedId childScope) {
        return new DiagnosticContext(correlationId, childId, some(operationId), childScope);
    }
}
