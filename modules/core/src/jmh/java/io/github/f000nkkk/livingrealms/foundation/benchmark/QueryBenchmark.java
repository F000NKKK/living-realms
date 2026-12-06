package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.InvalidPageLimit;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.Page;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.PageLimit;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.Query;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.QueryContext;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.QueryHandler;
import io.github.f000nkkk.livingrealms.foundation.messaging.query.Queries;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class QueryBenchmark {

    private static final UUID ID = new UUID(0, 1);
    private final QueryContext context = new QueryContext(ID, ID,
            DiagnosticContext.root(ID, new NamespacedId("benchmark", "query")), none(), PageLimit.DEFAULT);
    private final Read query = new Read(42);
    private final List<Integer> items = java.util.stream.IntStream.range(0, PageLimit.DEFAULT_VALUE).boxed().toList();
    private final QueryHandler<Read, Integer, InvalidPageLimit> handler = (request, ctx) -> ok(request.value());

    private record Read(int value) implements Query<Integer, InvalidPageLimit> {
    }

    @Benchmark
    public Object direct() {
        return Queries.execute(handler, query, context);
    }

    @Benchmark
    public Object scheduled() {
        return Queries.submit(handler, query, context, Runnable::run).stage().toCompletableFuture().join();
    }

    @Benchmark
    public Object page() {
        return new Page<>(items, none(), Revision.INITIAL, PageLimit.DEFAULT);
    }
}
