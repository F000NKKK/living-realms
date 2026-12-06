package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.UUID;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.foundation.logging.NoOpLogger;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class DiagnosticsBenchmark {

    private final NamespacedId scope = new NamespacedId("test", "scope");
    private final DiagnosticContext root = DiagnosticContext.root(new UUID(0, 1), scope);
    private final UUID child = new UUID(0, 2);
    private final Logger logger = NoOpLogger.INSTANCE;

    @Benchmark
    public Object childContext() {
        return root.child(child, scope);
    }

    @Benchmark
    public void disabledLogging() {
        logger.log(LogLevel.DEBUG, () -> new LogEvent(scope, "Debug", Map.of(), some(root), none()));
    }
}
