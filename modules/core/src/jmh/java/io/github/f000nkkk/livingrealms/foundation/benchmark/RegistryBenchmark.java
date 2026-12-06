package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistryBuilder;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistryEntry;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistrySnapshot;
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
public class RegistryBenchmark {

    private static final int ENTRY_COUNT = 1024;
    private static final String NAMESPACE = "benchmark";
    private static final String PREFIX = "entry/";
    private RegistryBuilder<Integer> builder;
    private RegistrySnapshot<Integer> snapshot;
    private NamespacedId key;

    @Setup
    public void setup() {
        builder = new RegistryBuilder<>();
        for (int i = 0; i < ENTRY_COUNT; i++) {
            builder.register(new RegistryEntry<>(new NamespacedId(NAMESPACE, PREFIX + i), i));
        }
        key = new NamespacedId(NAMESPACE, PREFIX + (ENTRY_COUNT / 2));
        snapshot = builder.build(Revision.INITIAL);
    }

    @Benchmark
    public Object lookup() {
        return snapshot.find(key);
    }

    @Benchmark
    public Object freeze() {
        return builder.build(Revision.INITIAL);
    }
}
