package io.github.f000nkkk.livingrealms.foundation.logging;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

final class LoggingTest {

    private static final NamespacedId ID = new NamespacedId("test", "event");
    private static final LogEvent EVENT = new LogEvent(ID, "Event", Map.of(), none(), none());

    private record Entry(LogLevel level, LogEvent event) { }

    private static final class RecordingLogger implements Logger {
        private final List<Entry> entries = new ArrayList<>();
        private boolean enabled;

        @Override
        public boolean isEnabled(LogLevel level) {
            return enabled;
        }

        @Override
        public void emit(LogLevel level, LogEvent event) {
            entries.add(new Entry(level, event));
        }
    }

    @Test
    void disabledLevelsDoNotEvaluateEvents() {
        var logger = new RecordingLogger();
        for (LogLevel level : LogLevel.values()) {
            logger.log(level, () -> fail("Disabled supplier evaluated"));
        }
        assertEquals(List.of(), logger.entries);
    }

    @Test
    void enabledLevelsEvaluateExactlyOnceAndPreserveEvent() {
        var logger = new RecordingLogger();
        logger.enabled = true;
        var count = new AtomicInteger();
        for (LogLevel level : LogLevel.values()) {
            logger.log(level, () -> {
                count.incrementAndGet();
                return EVENT;
            });
        }
        assertEquals(LogLevel.values().length, count.get());
        assertEquals(List.of(LogLevel.values()), logger.entries.stream().map(Entry::level).toList());
        for (var entry : logger.entries) {
            assertSame(EVENT, entry.event());
        }
    }

    @Test
    void eventsDefensivelyCopyFieldsAndRetainContextAndCause() {
        var mutable = new HashMap<>(Map.of("revision", "42"));
        var context = DiagnosticContext.root(new UUID(0, 1), ID);
        var cause = new IllegalStateException("internal");
        var event = new LogEvent(ID, "Event", mutable, some(context), some(cause));
        mutable.clear();
        assertEquals(ID, event.id());
        assertEquals("Event", event.template());
        assertEquals(Map.of("revision", "42"), event.fields());
        assertEquals(some(context), event.context());
        assertEquals(some(cause), event.cause());
        assertThrows(UnsupportedOperationException.class, () -> event.fields().clear());
    }

    @Test
    void validatesEventAndLoggerArguments() {
        assertThrows(NullPointerException.class, () -> new LogEvent(null, "", Map.of(), none(), none()));
        assertThrows(NullPointerException.class, () -> new LogEvent(ID, null, Map.of(), none(), none()));
        assertThrows(NullPointerException.class, () -> new LogEvent(ID, "", null, none(), none()));
        assertThrows(NullPointerException.class, () -> new LogEvent(ID, "", Map.of(), null, none()));
        assertThrows(NullPointerException.class, () -> new LogEvent(ID, "", Map.of(), none(), null));
        var logger = new RecordingLogger();
        assertThrows(NullPointerException.class, () -> logger.log(null, () -> EVENT));
        assertThrows(NullPointerException.class, () -> logger.log(LogLevel.INFO, null));
        logger.enabled = true;
        assertThrows(NullPointerException.class, () -> logger.log(LogLevel.INFO, () -> null));
        var defect = new IllegalStateException("supplier");
        assertSame(defect, assertThrows(IllegalStateException.class,
                () -> logger.log(LogLevel.INFO, () -> { throw defect; })));
    }

    @Test
    void noOpLoggerIsDisabledAndInjectable() {
        LoggerFactory factory = category -> NoOpLogger.INSTANCE;
        Logger logger = factory.get(ID);
        for (LogLevel level : LogLevel.values()) {
            assertFalse(logger.isEnabled(level));
            logger.log(level, () -> fail("No-op supplier evaluated"));
            logger.emit(level, EVENT);
        }
        assertThrows(NullPointerException.class, () -> logger.isEnabled(null));
        assertThrows(NullPointerException.class, () -> logger.emit(null, EVENT));
        assertThrows(NullPointerException.class, () -> logger.emit(LogLevel.INFO, null));
    }
}
