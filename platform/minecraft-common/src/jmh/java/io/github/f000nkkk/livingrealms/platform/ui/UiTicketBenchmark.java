package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

/** Ticket churn and repeated issuance, excluding UUID generation and world capture. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class UiTicketBenchmark {
    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID FIRST = new UUID(1, 1);
    private static final UUID SECOND = new UUID(1, 2);
    private static final String CONTEXT = "offer";
    private static final int SCOPE = 42;
    private static final long INTERVAL = 2;
    private final UiRequestGate<Integer, String> refresh = new UiRequestGate<>(1, 10, INTERVAL);
    private final UiRequestGate<Integer, String> churn = new UiRequestGate<>(1, 10, INTERVAL);
    private long tick;

    @Benchmark
    public boolean repeatedIssue() {
        tick += INTERVAL;
        var token = (tick & INTERVAL) == 0 ? FIRST : SECOND;
        return refresh.issue(PLAYER, SCOPE, token, CONTEXT, tick)
                && refresh.consume(PLAYER, SCOPE, token, CONTEXT, tick);
    }

    @Benchmark
    public boolean closeAndReopen() {
        return churn.issue(PLAYER, SCOPE, FIRST, CONTEXT, 0)
                && churn.consume(PLAYER, SCOPE, FIRST, CONTEXT, 0)
                && churn.close(PLAYER, SCOPE);
    }
}
