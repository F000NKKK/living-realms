package io.github.f000nkkk.livingrealms.platform.logging;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.TearDown;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.Level;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class Slf4jBenchmark {

    private static final NamespacedId CATEGORY = new NamespacedId("benchmark", "logging");
    private LoggerContext context;
    private Logger logger;

    @Setup
    public void setup() {
        context = new LoggerContext();
        context.start();
        var backend = context.getLogger(CATEGORY.toString());
        backend.setLevel(Level.OFF);
        logger = new Slf4jLogger(backend);
    }

    @TearDown
    public void close() {
        context.stop();
    }

    @Benchmark
    public void disabledLogging() {
        logger.log(LogLevel.DEBUG, () -> new LogEvent(CATEGORY, "Benchmark", Map.of(), none(), none()));
    }
}
