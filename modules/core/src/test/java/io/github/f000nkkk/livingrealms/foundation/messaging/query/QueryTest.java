package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class QueryTest {

    private static final UUID ID = new UUID(0, 1);
    private static final UUID ACTOR = new UUID(0, 2);
    private static final UUID FILTER = new UUID(0, 3);
    private static final UUID TOKEN = new UUID(0, 4);
    private static final NamespacedId SCOPE = new NamespacedId("test", "scope");
    private static final NamespacedId TYPE = new NamespacedId("test", "query");
    private static final Revision REVISION = new Revision(7);
    private static final DiagnosticContext DIAGNOSTICS = DiagnosticContext.root(ID, SCOPE);
    private static final QueryContext CONTEXT = new QueryContext(ID, ACTOR, DIAGNOSTICS,
            some(REVISION), PageLimit.DEFAULT);
    private static final CursorBinding BINDING = new CursorBinding(TYPE, SCOPE, ACTOR, FILTER, REVISION);
    private static final PageCursor CURSOR = new PageCursor(TOKEN, BINDING);
    private static final int WORKERS = 4;
    private static final int REQUESTS = 128;
    private static final int TIMEOUT_SECONDS = 5;

    private record Read(int value) implements Query<Integer, InvalidPageLimit> {
    }

    private static final Read REQUEST = new Read(42);
    private static final QueryHandler<Read, Integer, InvalidPageLimit> SUCCESS = (query, context) -> ok(query.value());
    private static final AsyncQueryHandler<Read, Integer, InvalidPageLimit> ASYNC =
            (query, context) -> CompletableFuture.completedFuture(ok(query.value()));

    @Test
    void limitsEnforceBothBoundaries() {
        assertEquals(PageLimit.DEFAULT_VALUE, PageLimit.DEFAULT.value());
        assertEquals(ok(new PageLimit(1)), PageLimit.of(1));
        assertEquals(ok(new PageLimit(PageLimit.MAXIMUM)), PageLimit.of(PageLimit.MAXIMUM));
        for (int value : new int[]{Integer.MIN_VALUE, -1, 0, PageLimit.MAXIMUM + 1, Integer.MAX_VALUE}) {
            var error = new InvalidPageLimit(value, PageLimit.MAXIMUM);
            assertEquals(err(error), PageLimit.of(value));
            assertEquals(value, error.requested());
            assertEquals(PageLimit.MAXIMUM, error.maximum());
            assertSame(QueryErrors.INVALID_LIMIT, error.descriptor());
            assertThrows(IllegalArgumentException.class, () -> new PageLimit(value));
        }
    }

    @Test
    void contextEnforcesMinimumSnapshotRevision() {
        assertEquals(ID, CONTEXT.queryId());
        assertEquals(ACTOR, CONTEXT.actorId());
        assertSame(DIAGNOSTICS, CONTEXT.diagnostics());
        assertEquals(some(REVISION), CONTEXT.minimumRevision());
        assertEquals(PageLimit.DEFAULT, CONTEXT.limit());
        assertEquals(ok(), CONTEXT.validateRevision(REVISION));
        assertEquals(ok(), CONTEXT.validateRevision(new Revision(8)));
        var error = new SnapshotTooOld(REVISION, Revision.INITIAL);
        assertEquals(err(error), CONTEXT.validateRevision(Revision.INITIAL));
        assertEquals(REVISION, error.minimum());
        assertEquals(Revision.INITIAL, error.actual());
        assertSame(QueryErrors.SNAPSHOT_TOO_OLD, error.descriptor());
        var unrestricted = new QueryContext(ID, ACTOR, DIAGNOSTICS, none(), PageLimit.DEFAULT);
        assertEquals(ok(), unrestricted.validateRevision(Revision.INITIAL));
        assertThrows(NullPointerException.class, () -> CONTEXT.validateRevision(null));
        assertThrows(NullPointerException.class, () -> new SnapshotTooOld(null, REVISION));
        assertThrows(NullPointerException.class, () -> new SnapshotTooOld(REVISION, null));
        assertThrows(NullPointerException.class, () -> new QueryContext(null, ACTOR, DIAGNOSTICS, none(), PageLimit.DEFAULT));
        assertThrows(NullPointerException.class, () -> new QueryContext(ID, null, DIAGNOSTICS, none(), PageLimit.DEFAULT));
        assertThrows(NullPointerException.class, () -> new QueryContext(ID, ACTOR, null, none(), PageLimit.DEFAULT));
        assertThrows(NullPointerException.class, () -> new QueryContext(ID, ACTOR, DIAGNOSTICS, null, PageLimit.DEFAULT));
        assertThrows(NullPointerException.class, () -> new QueryContext(ID, ACTOR, DIAGNOSTICS, none(), null));
    }

    @Test
    void cursorIsBoundToActorScopeFilterTypeAndRevision() {
        assertEquals(TOKEN, CURSOR.token());
        assertSame(BINDING, CURSOR.binding());
        assertEquals(TYPE, BINDING.queryType());
        assertEquals(SCOPE, BINDING.scope());
        assertEquals(ACTOR, BINDING.actorId());
        assertEquals(FILTER, BINDING.filterId());
        assertEquals(REVISION, BINDING.revision());
        assertEquals(ok(), CURSOR.validate(BINDING));
        var mismatches = List.of(
                new CursorBinding(SCOPE, SCOPE, ACTOR, FILTER, REVISION),
                new CursorBinding(TYPE, TYPE, ACTOR, FILTER, REVISION),
                new CursorBinding(TYPE, SCOPE, ID, FILTER, REVISION),
                new CursorBinding(TYPE, SCOPE, ACTOR, ID, REVISION),
                new CursorBinding(TYPE, SCOPE, ACTOR, FILTER, Revision.INITIAL));
        for (var mismatch : mismatches) {
            assertEquals(err(new CursorMismatch()), CURSOR.validate(mismatch));
        }
        assertSame(QueryErrors.CURSOR_MISMATCH, new CursorMismatch().descriptor());
        assertThrows(NullPointerException.class, () -> CURSOR.validate(null));
        assertThrows(NullPointerException.class, () -> new PageCursor(null, BINDING));
        assertThrows(NullPointerException.class, () -> new PageCursor(TOKEN, null));
        assertThrows(NullPointerException.class, () -> new CursorBinding(null, SCOPE, ACTOR, FILTER, REVISION));
        assertThrows(NullPointerException.class, () -> new CursorBinding(TYPE, null, ACTOR, FILTER, REVISION));
        assertThrows(NullPointerException.class, () -> new CursorBinding(TYPE, SCOPE, null, FILTER, REVISION));
        assertThrows(NullPointerException.class, () -> new CursorBinding(TYPE, SCOPE, ACTOR, null, REVISION));
        assertThrows(NullPointerException.class, () -> new CursorBinding(TYPE, SCOPE, ACTOR, FILTER, null));
    }

    @Test
    void pagesAreBoundedImmutableAndRevisionConsistent() {
        var limit = new PageLimit(2);
        var source = new ArrayList<>(List.of("a", "b"));
        var page = new Page<>(source, some(CURSOR), REVISION, limit);
        source.clear();
        assertEquals(List.of("a", "b"), page.items());
        assertEquals(some(CURSOR), page.nextCursor());
        assertEquals(REVISION, page.snapshotRevision());
        assertEquals(limit, page.limit());
        assertThrows(UnsupportedOperationException.class, () -> page.items().clear());
        assertEquals(none(), new Page<>(List.of(), none(), REVISION, limit).nextCursor());
        assertThrows(IllegalArgumentException.class, () -> new Page<>(List.of("a", "b", "c"), none(), REVISION, limit));
        assertThrows(IllegalArgumentException.class, () -> new Page<>(List.of("a"), some(CURSOR), Revision.INITIAL, limit));
        assertThrows(NullPointerException.class, () -> new Page<>(null, none(), REVISION, limit));
        assertThrows(NullPointerException.class, () -> new Page<>(List.of(), null, REVISION, limit));
        assertThrows(NullPointerException.class, () -> new Page<>(List.of(), none(), null, limit));
        assertThrows(NullPointerException.class, () -> new Page<>(List.of(), none(), REVISION, null));
    }

    @Test
    void directAndDeferredQueriesPreserveContextAndTypedErrors() {
        QueryHandler<Read, Integer, InvalidPageLimit> handler = (query, context) -> {
            assertSame(REQUEST, query);
            assertSame(CONTEXT, context);
            return ok(query.value());
        };
        assertEquals(ok(REQUEST.value()), Queries.execute(handler, REQUEST, CONTEXT));
        var queue = new ArrayDeque<Runnable>();
        var scheduled = Queries.submit(handler, REQUEST, CONTEXT, queue::add).stage().toCompletableFuture();
        assertFalse(scheduled.isDone());
        queue.remove().run();
        assertEquals(ok(REQUEST.value()), scheduled.join());
        var pending = new CompletableFuture<Result<Integer, InvalidPageLimit>>();
        AsyncQueryHandler<Read, Integer, InvalidPageLimit> async = (query, context) -> {
            assertSame(REQUEST, query);
            assertSame(CONTEXT, context);
            return pending;
        };
        var output = Queries.executeAsync(async, REQUEST, CONTEXT, queue::add).stage().toCompletableFuture();
        assertFalse(output.isDone());
        queue.remove().run();
        assertFalse(output.isDone());
        var error = new InvalidPageLimit(0, PageLimit.MAXIMUM);
        pending.complete(err(error));
        assertEquals(err(error), output.join());
        assertTrue(queue.isEmpty());
        assertEquals(err(error), Queries.execute((query, context) -> err(error), REQUEST, CONTEXT));
    }

    @Test
    void rejectsNullAndUnexpectedDefectsAtInvocationBoundaries() {
        assertThrows(NullPointerException.class, () -> Queries.execute(null, REQUEST, CONTEXT));
        assertThrows(NullPointerException.class, () -> Queries.execute(SUCCESS, null, CONTEXT));
        assertThrows(NullPointerException.class, () -> Queries.execute(SUCCESS, REQUEST, null));
        assertThrows(NullPointerException.class, () -> Queries.execute((query, context) -> null, REQUEST, CONTEXT));
        assertThrows(NullPointerException.class, () -> Queries.submit(null, REQUEST, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Queries.submit(SUCCESS, null, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Queries.submit(SUCCESS, REQUEST, null, Runnable::run));
        assertThrows(NullPointerException.class, () -> Queries.submit(SUCCESS, REQUEST, CONTEXT, null));
        assertThrows(NullPointerException.class, () -> Queries.executeAsync(null, REQUEST, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Queries.executeAsync(ASYNC, null, CONTEXT, Runnable::run));
        assertThrows(NullPointerException.class, () -> Queries.executeAsync(ASYNC, REQUEST, null, Runnable::run));
        assertThrows(NullPointerException.class, () -> Queries.executeAsync(ASYNC, REQUEST, CONTEXT, null));
        assertThrows(CompletionException.class, () -> Queries.executeAsync((query, context) -> null, REQUEST, CONTEXT,
                Runnable::run).stage().toCompletableFuture().join());
        var defect = new IllegalStateException();
        assertSame(defect, assertThrows(IllegalStateException.class, () -> Queries.execute((query, context) -> {
            throw defect;
        }, REQUEST, CONTEXT)));
        assertThrows(RejectedExecutionException.class, () -> Queries.submit(SUCCESS, REQUEST, CONTEXT,
                task -> { throw new RejectedExecutionException(); }));
        assertThrows(CompletionException.class, () -> Queries.executeAsync(ASYNC, REQUEST, CONTEXT,
                task -> { throw new RejectedExecutionException(); }).stage().toCompletableFuture().join());
    }

    @Test
    @Timeout(20)
    void concurrentQueriesPreserveIndependentContexts() throws Exception {
        var pool = Executors.newFixedThreadPool(WORKERS);
        try {
            var results = new ArrayList<CompletableFuture<Result<Integer, InvalidPageLimit>>>();
            for (int i = 0; i < REQUESTS; i++) {
                var queryId = new UUID(0, i);
                var context = new QueryContext(queryId, ACTOR, DiagnosticContext.root(queryId, SCOPE),
                        none(), PageLimit.DEFAULT);
                QueryHandler<Read, Integer, InvalidPageLimit> handler = (query, received) -> {
                    assertSame(context, received);
                    return ok(query.value());
                };
                results.add(Queries.submit(handler, new Read(i), context, pool).stage().toCompletableFuture());
            }
            for (int i = 0; i < REQUESTS; i++) {
                assertEquals(ok(i), results.get(i).get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }
}
