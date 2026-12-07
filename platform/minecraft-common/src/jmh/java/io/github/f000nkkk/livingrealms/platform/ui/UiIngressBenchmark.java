package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.HashSet;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/** Compare the old per-tick set with the bounded LRMS admission store, including reset. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class UiIngressBenchmark {

    private static final int CAPACITY = 256;
    private static final long BUDGET = 16 * 1024L;

    @Param({"1", "32", "256"})
    public int players;
    private UUID[] ids;
    private UiIngress ingress;
    private HashSet<UUID> reference;

    @Setup
    public void setup() {
        ingress = UiIngress.create(CAPACITY, new MemoryBudget(BUDGET)).ok().toOptional().orElseThrow();
        reference = new HashSet<>();
        ids = new UUID[players];
        var random = new Random(0x4c52L);
        for (int i = 0; i < ids.length; i++) {
            ids[i] = new UUID(random.nextLong(), random.nextLong());
        }
    }

    @TearDown
    public void tearDown() {
        ingress.close();
    }

    @Benchmark
    public int lrmsAdmission() {
        int accepted = 0;
        for (var id : ids) {
            if (ingress.admit(id)) {
                accepted++;
            }
            if (ingress.admit(id)) {
                accepted++;
            }
        }
        ingress.nextTick();
        return accepted;
    }

    @Benchmark
    public int hashSetAdmission() {
        int accepted = 0;
        for (var id : ids) {
            if (reference.size() < CAPACITY && reference.add(id)) {
                accepted++;
            }
            if (reference.size() < CAPACITY && reference.add(id)) {
                accepted++;
            }
        }
        reference.clear();
        return accepted;
    }
}
