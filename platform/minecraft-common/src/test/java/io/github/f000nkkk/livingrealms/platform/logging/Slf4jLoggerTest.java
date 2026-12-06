package io.github.f000nkkk.livingrealms.platform.logging;

import java.util.Map;
import java.util.UUID;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class Slf4jLoggerTest {

    private static final NamespacedId CATEGORY = new NamespacedId("test", "logger");
    private static final String MESSAGE = "Index rebuilt";
    private static final UUID ROOT = new UUID(0, 1);
    private static final UUID CHILD = new UUID(0, 2);

    @Test
    void mapsEveryLevelAndPreservesStructuredFields() {
        var context = new LoggerContext();
        try {
            context.start();
            var backend = context.getLogger(CATEGORY.toString());
            backend.setLevel(ch.qos.logback.classic.Level.TRACE);
            var appender = new ListAppender<ILoggingEvent>();
            appender.start();
            backend.addAppender(appender);
            var logger = new Slf4jLogger(backend);
            var root = DiagnosticContext.root(ROOT, CATEGORY);
            var child = root.child(CHILD, CATEGORY);
            var error = new IllegalStateException("internal");
            var event = new LogEvent(CATEGORY, MESSAGE, Map.of("count", "7"), some(child), some(error));
            for (LogLevel level : LogLevel.values()) {
                assertTrue(logger.isEnabled(level));
                logger.log(level, () -> event);
            }
            assertEquals(LogLevel.values().length, appender.list.size());
            for (int i = 0; i < appender.list.size(); i++) {
                var recorded = appender.list.get(i);
                assertEquals(LogLevel.values()[i].name(), recorded.getLevel().toString());
                assertEquals(MESSAGE, recorded.getFormattedMessage());
                var fields = new java.util.HashMap<String, Object>();
                recorded.getKeyValuePairs().forEach(pair -> fields.put(pair.key, pair.value));
                assertEquals(Map.of("event_id", CATEGORY.toString(), "field.count", "7",
                        "correlation_id", ROOT.toString(), "operation_id", CHILD.toString(),
                        "parent_operation_id", ROOT.toString(), "scope", CATEGORY.toString()), fields);
                assertEquals(error.getClass().getName(), recorded.getThrowableProxy().getClassName());
            }
            logger.emit(LogLevel.INFO, new LogEvent(CATEGORY, MESSAGE, Map.of(), some(root), none()));
            logger.emit(LogLevel.INFO, new LogEvent(CATEGORY, MESSAGE, Map.of(), none(), none()));
            assertEquals(LogLevel.values().length + 2, appender.list.size());
        } finally {
            context.stop();
        }
    }

    @Test
    void disabledLoggingAndInvalidArguments() {
        var context = new LoggerContext();
        try {
            var backend = context.getLogger(CATEGORY.toString());
            backend.setLevel(ch.qos.logback.classic.Level.OFF);
            var logger = new Slf4jLogger(backend);
            assertFalse(logger.isEnabled(LogLevel.INFO));
            logger.log(LogLevel.INFO, () -> fail("Disabled supplier evaluated"));
            assertThrows(NullPointerException.class, () -> logger.isEnabled(null));
            assertThrows(NullPointerException.class, () -> logger.emit(LogLevel.INFO, null));
        } finally {
            context.stop();
        }
        assertThrows(NullPointerException.class, () -> new Slf4jLogger(null));
        var factory = new Slf4jLoggerFactory();
        assertTrue(factory.get(CATEGORY) instanceof Slf4jLogger);
        assertThrows(NullPointerException.class, () -> factory.get(null));
    }
}
