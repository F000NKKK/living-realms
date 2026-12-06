package io.github.f000nkkk.livingrealms.foundation.logging;

import java.util.Map;
import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

/** Structured internal event. Callers must supply non-sensitive, approved fields. */
public record LogEvent(NamespacedId id, String template, Map<String, String> fields,
                       Option<DiagnosticContext> context, Option<Throwable> cause) {

    public LogEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(template, "template");
        fields = Map.copyOf(fields);
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(cause, "cause");
    }
}
