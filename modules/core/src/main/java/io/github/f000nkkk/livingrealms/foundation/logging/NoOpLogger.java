package io.github.f000nkkk.livingrealms.foundation.logging;

import java.util.Objects;

/** Explicit disabled sink for isolated execution and tests. */
public enum NoOpLogger implements Logger {
    INSTANCE;

    @Override
    public boolean isEnabled(LogLevel level) {
        Objects.requireNonNull(level, "level");
        return false;
    }

    @Override
    public void emit(LogLevel level, LogEvent event) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(event, "event");
    }
}
