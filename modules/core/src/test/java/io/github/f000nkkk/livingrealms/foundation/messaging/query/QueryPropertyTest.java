package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class QueryPropertyTest {

    private static final UUID ID = new UUID(0, 1);
    private static final QueryContext CONTEXT = new QueryContext(ID, ID,
            DiagnosticContext.root(ID, new NamespacedId("test", "query")), none(), PageLimit.DEFAULT);

    private record Read(int value) implements Query<Integer, InvalidPageLimit> {
    }

    @Property(tries = 1000, seed = "20261220")
    void limitAcceptanceMatchesDeclaredInterval(@ForAll int value) {
        assertEquals(value > 0 && value <= PageLimit.MAXIMUM, PageLimit.of(value).isOk());
    }

    @Property(tries = 1000, seed = "20261221")
    void queryExecutionModesAgree(@ForAll int value) {
        var query = new Read(value);
        QueryHandler<Read, Integer, InvalidPageLimit> handler = (request, context) -> ok(request.value());
        AsyncQueryHandler<Read, Integer, InvalidPageLimit> async =
                (request, context) -> CompletableFuture.completedFuture(handler.handle(request, context));
        var expected = Queries.execute(handler, query, CONTEXT);
        assertEquals(expected, Queries.submit(handler, query, CONTEXT, Runnable::run).stage().toCompletableFuture().join());
        assertEquals(expected, Queries.executeAsync(async, query, CONTEXT, Runnable::run)
                .stage().toCompletableFuture().join());
    }
}
