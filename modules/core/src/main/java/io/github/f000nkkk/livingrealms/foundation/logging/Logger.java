package io.github.f000nkkk.livingrealms.foundation.logging;

import java.util.Objects;
import java.util.function.Supplier;

/** Backend-independent logging port. Implementations must not block simulation ticks. */
public interface Logger {

    boolean isEnabled(LogLevel level);

    void emit(LogLevel level, LogEvent event);

    /** Evaluates the supplier once and only when the level is enabled. */
    default void log(LogLevel level, Supplier<LogEvent> event) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(event, "event");
        if (isEnabled(level)) {
            emit(level, Objects.requireNonNull(event.get(), "log event"));
        }
    }
}
