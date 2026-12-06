package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.persistence.repository.InMemoryRepository;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class RepositoryBenchmark {

    private static final int ENTRY_COUNT = 1024;
    private static final int KEY = ENTRY_COUNT / 2;
    private InMemoryRepository<Integer, Integer> repository;

    @Setup
    public void setup() {
        repository = new InMemoryRepository<>();
        for (int i = 0; i < ENTRY_COUNT; i++) {
            repository.create(i, i);
        }
    }

    @Benchmark
    public Object lookup() {
        return repository.find(KEY);
    }

    @Benchmark
    public Object snapshot() {
        return repository.snapshot();
    }

    @Benchmark
    public Object replace() {
        return repository.snapshot().find(KEY).match(
                entity -> repository.replace(KEY, entity.revision(), entity.value()),
                () -> { throw new IllegalStateException(); });
    }
}
