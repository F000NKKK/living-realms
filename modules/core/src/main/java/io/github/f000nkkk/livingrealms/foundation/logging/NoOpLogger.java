package io.github.f000nkkk.livingrealms.foundation.logging;

import static java.util.Objects.requireNonNull;


/** Explicit disabled sink for isolated execution and tests. */
public enum NoOpLogger implements Logger {
    INSTANCE;

    @Override
    public boolean isEnabled(LogLevel level) {
        requireNonNull(level);
        return false;
    }

    @Override
    public void emit(LogLevel level, LogEvent event) {
        requireNonNull(level);
        requireNonNull(event);
    }
}
