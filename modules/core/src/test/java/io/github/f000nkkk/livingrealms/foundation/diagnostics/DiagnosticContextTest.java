package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DiagnosticContextTest {

    private static final NamespacedId SCOPE = new NamespacedId("test", "scope");
    private static final UUID ROOT = new UUID(0, 1);
    private static final UUID CHILD = new UUID(0, 2);

    @Test
    void rootAndChildPreserveCorrelationAndCausation() {
        var root = DiagnosticContext.root(ROOT, SCOPE);
        var childScope = new NamespacedId("test", "child");
        var child = root.child(CHILD, childScope);
        assertEquals(ROOT, root.correlationId());
        assertEquals(ROOT, root.operationId());
        assertEquals(none(), root.parentOperationId());
        assertEquals(SCOPE, root.scope());
        assertEquals(ROOT, child.correlationId());
        assertEquals(CHILD, child.operationId());
        assertEquals(some(ROOT), child.parentOperationId());
        assertEquals(childScope, child.scope());
        assertEquals(some(CHILD), child.child(new UUID(0, 3), SCOPE).parentOperationId());
        assertEquals(ROOT, child.child(new UUID(0, 3), SCOPE).correlationId());
    }

    @Test
    void rejectsInvalidTrustedArguments() {
        assertThrows(NullPointerException.class, () -> new DiagnosticContext(null, ROOT, none(), SCOPE));
        assertThrows(NullPointerException.class, () -> new DiagnosticContext(ROOT, null, none(), SCOPE));
        assertThrows(NullPointerException.class, () -> new DiagnosticContext(ROOT, ROOT, null, SCOPE));
        assertThrows(NullPointerException.class, () -> new DiagnosticContext(ROOT, ROOT, none(), null));
    }

    @Test
    @Timeout(10)
    void contextCanBePassedExplicitlyBetweenWorkers() throws Exception {
        var root = DiagnosticContext.root(ROOT, SCOPE);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var child = CompletableFuture.supplyAsync(() -> root.child(CHILD, SCOPE), pool)
                    .thenApplyAsync(context -> {
                        assertEquals(ROOT, context.correlationId());
                        assertEquals(some(ROOT), context.parentOperationId());
                        return context;
                    }, pool);
            assertEquals(root.child(CHILD, SCOPE), child.get(5, TimeUnit.SECONDS));
            assertEquals(none(), root.parentOperationId());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void noOpMetricsReuseHandlesAndAcceptObservations() {
        Metrics metrics = NoOpMetrics.INSTANCE;
        assertSame(metrics.counter(SCOPE), metrics.counter(SCOPE));
        assertSame(metrics.gauge(SCOPE), metrics.gauge(SCOPE));
        assertSame(metrics.histogram(SCOPE), metrics.histogram(SCOPE));
        metrics.counter(SCOPE).increment();
        metrics.counter(SCOPE).add(5);
        metrics.gauge(SCOPE).set(-10);
        metrics.histogram(SCOPE).record(42);
        assertThrows(NullPointerException.class, () -> metrics.counter(null));
        assertThrows(NullPointerException.class, () -> metrics.gauge(null));
        assertThrows(NullPointerException.class, () -> metrics.histogram(null));
        var amount = new AtomicLong();
        Counter counter = amount::addAndGet;
        counter.increment();
        assertEquals(1L, amount.get());
    }
}
