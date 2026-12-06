package io.github.f000nkkk.livingrealms.foundation.logging;

import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

/** Structured internal event. Callers must supply non-sensitive, approved fields. */
public record LogEvent(NamespacedId id, String template, Map<String, String> fields,
                       Option<DiagnosticContext> context, Option<Throwable> cause) {

    public LogEvent {
        requireNonNull(id);
        requireNonNull(template);
        fields = Map.copyOf(fields);
        requireNonNull(context);
        requireNonNull(cause);
    }
}
