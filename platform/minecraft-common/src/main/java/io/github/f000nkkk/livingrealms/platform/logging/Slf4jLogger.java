package io.github.f000nkkk.livingrealms.platform.logging;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;

import org.slf4j.event.Level;

/** SLF4J bridge. Delivery and buffering are owned by the configured logging backend. */
public final class Slf4jLogger implements Logger {

    private static final String EVENT_ID = "event_id";
    private static final String CORRELATION_ID = "correlation_id";
    private static final String OPERATION_ID = "operation_id";
    private static final String PARENT_OPERATION_ID = "parent_operation_id";
    private static final String SCOPE = "scope";
    private static final String FIELD_PREFIX = "field.";

    private final org.slf4j.Logger delegate;

    public Slf4jLogger(org.slf4j.Logger delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isEnabled(LogLevel level) {
        return delegate.isEnabledForLevel(toLevel(level));
    }

    @Override
    public void emit(LogLevel level, LogEvent event) {
        Objects.requireNonNull(event, "event");
        var builder = delegate.atLevel(toLevel(level));
        builder.addKeyValue(EVENT_ID, event.id().toString());
        event.fields().forEach((key, value) -> builder.addKeyValue(FIELD_PREFIX + key, value));
        event.context().inspect(context -> {
            builder.addKeyValue(CORRELATION_ID, context.correlationId().toString());
            builder.addKeyValue(OPERATION_ID, context.operationId().toString());
            builder.addKeyValue(SCOPE, context.scope().toString());
            context.parentOperationId().inspect(parent -> builder.addKeyValue(PARENT_OPERATION_ID, parent.toString()));
        });
        event.cause().inspect(builder::setCause);
        builder.log(event.template());
    }

    private static Level toLevel(LogLevel level) {
        return switch (level) {
            case TRACE -> Level.TRACE;
            case DEBUG -> Level.DEBUG;
            case INFO -> Level.INFO;
            case WARN -> Level.WARN;
            case ERROR -> Level.ERROR;
        };
    }
}
