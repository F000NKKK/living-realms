package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.EntityHandle;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class IdentityBenchmark {

    private final String id = "livingrealms:spatial/road";
    private final Revision revision = new Revision(1234);
    private final EntityHandle handle = new EntityHandle(42, 7);

    @Benchmark
    public Object parseId() {
        return NamespacedId.parse(id);
    }

    @Benchmark
    public Object nextRevision() {
        return revision.next();
    }

    @Benchmark
    public long packHandle() {
        return handle.packed();
    }
}
