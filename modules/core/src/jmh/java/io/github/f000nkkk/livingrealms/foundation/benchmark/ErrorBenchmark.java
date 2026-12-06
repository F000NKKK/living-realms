package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorRegistry;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class ErrorBenchmark {

    private final ErrorCode code = new ErrorCode("test:conflict");
    private final ErrorDescriptor descriptor = new ErrorDescriptor(code, ErrorCategory.CONFLICT, "conflict");
    private final ErrorRegistry registry = ErrorRegistry.empty().register(descriptor).unwrapOrElse(error -> {
        throw new AssertionError(error);
    });

    @Benchmark
    public Object parseCode() {
        return ErrorCode.parse(code.value());
    }

    @Benchmark
    public Object lookupDescriptor() {
        return registry.find(code);
    }
}
