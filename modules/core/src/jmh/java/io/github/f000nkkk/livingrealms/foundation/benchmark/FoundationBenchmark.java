package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class FoundationBenchmark {

    @Param({"1", "42", "-7"})
    public int value;

    private Result<Integer, String> success;
    private Result<Integer, String> failure;
    private Option<Integer> present;
    private Option<Integer> absent;

    @Setup
    public void setup() {
        success = ok(value);
        failure = err("missing");
        present = some(value);
        absent = none();
    }

    @Benchmark
    public int scalarBaseline() {
        return (value + 1) * 3;
    }

    @Benchmark
    public int resultSuccess() {
        return success.map(x -> x + 1).map(x -> x * 3).unwrapOr(0);
    }

    @Benchmark
    public int resultFailure() {
        return failure.map(x -> x + 1).map(x -> x * 3).unwrapOr(0);
    }

    @Benchmark
    public int optionPresent() {
        return present.map(x -> x + 1).map(x -> x * 3).unwrapOr(0);
    }

    @Benchmark
    public int optionAbsent() {
        return absent.map(x -> x + 1).map(x -> x * 3).unwrapOr(0);
    }
}
