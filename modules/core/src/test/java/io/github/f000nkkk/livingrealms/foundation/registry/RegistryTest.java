package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RegistryTest {

    private static final NamespacedId FIRST = new NamespacedId("test", "a");
    private static final NamespacedId SECOND = new NamespacedId("test", "b");
    private static final RegistryEntry<String> A = new RegistryEntry<>(FIRST, "first");
    private static final RegistryEntry<String> B = new RegistryEntry<>(SECOND, "second");

    @Test
    void rejectsDuplicatesAndFreezesSortedMembership() {
        var builder = new RegistryBuilder<String>();
        assertEquals(ok(), builder.register(B));
        var old = builder.build(Revision.INITIAL);
        assertEquals(ok(), builder.register(A));
        assertEquals(err(new DuplicateRegistryEntry(FIRST)),
                builder.register(new RegistryEntry<>(FIRST, "replacement")));
        var snapshot = builder.build(new Revision(1));
        assertEquals(List.of(B), old.entries());
        assertEquals(List.of(A, B), snapshot.entries());
        assertEquals(some(A.value()), snapshot.find(FIRST));
        assertEquals(none(), old.find(FIRST));
        assertEquals(new Revision(1), snapshot.revision());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.entries().clear());
    }

    @Test
    void replacesOnlyMatchingRevisionAndPreservesPreviousReaders() {
        var registry = new Registry<String>();
        var old = registry.snapshot();
        assertEquals(Revision.INITIAL, old.revision());
        var builder = new RegistryBuilder<String>();
        builder.register(A);
        var next = registry.replace(Revision.INITIAL, builder).unwrapOrElse(error -> {
            throw new AssertionError(error);
        });
        assertSame(next, registry.snapshot());
        assertEquals(new Revision(1), next.revision());
        assertEquals(List.of(), old.entries());
        assertEquals(List.of(A), next.entries());
        assertEquals(err(new RegistryRevisionConflict(Revision.INITIAL, next.revision())),
                registry.replace(Revision.INITIAL, builder));
        assertSame(next, registry.snapshot());
        builder.register(B);
        assertEquals(List.of(A), registry.snapshot().entries());
    }

    @Test
    void rejectsRevisionExhaustionAndNullContracts() {
        var builder = new RegistryBuilder<String>();
        var max = new Revision(Long.MAX_VALUE);
        var registry = new Registry<>(builder.build(max));
        assertEquals(err(new RegistryRevisionExhausted(max)), registry.replace(max, builder));
        assertEquals(max, registry.snapshot().revision());
        assertThrows(NullPointerException.class, () -> new Registry<String>(null));
        assertThrows(NullPointerException.class, () -> new RegistryEntry<>(null, "value"));
        assertThrows(NullPointerException.class, () -> new RegistryEntry<>(FIRST, null));
        assertThrows(NullPointerException.class, () -> builder.register(null));
        assertThrows(NullPointerException.class, () -> builder.build(null));
        assertThrows(NullPointerException.class, () -> registry.snapshot().find(null));
        assertThrows(NullPointerException.class, () -> registry.replace(null, builder));
        assertThrows(NullPointerException.class, () -> registry.replace(max, null));
        assertThrows(NullPointerException.class, () -> new DuplicateRegistryEntry(null));
        assertThrows(NullPointerException.class, () -> new RegistryRevisionConflict(null, max));
        assertThrows(NullPointerException.class, () -> new RegistryRevisionConflict(max, null));
        assertThrows(NullPointerException.class, () -> new RegistryRevisionExhausted(null));
        assertSame(RegistryErrors.DUPLICATE_ENTRY, new DuplicateRegistryEntry(FIRST).descriptor());
        assertSame(RegistryErrors.REVISION_CONFLICT, new RegistryRevisionConflict(max, max).descriptor());
        assertSame(RegistryErrors.REVISION_EXHAUSTED, new RegistryRevisionExhausted(max).descriptor());
    }

    @Test
    @Timeout(20)
    void concurrentWritersCannotBothCommitSameRevision() throws Exception {
        var registry = new Registry<String>();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> {
                var builder = new RegistryBuilder<String>();
                builder.register(A);
                ready.countDown();
                start.await();
                return registry.replace(Revision.INITIAL, builder);
            });
            var b = pool.submit(() -> {
                var builder = new RegistryBuilder<String>();
                builder.register(B);
                ready.countDown();
                start.await();
                return registry.replace(Revision.INITIAL, builder);
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            var results = List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
            assertEquals(1L, results.stream().filter(Result::isOk).count());
            assertEquals(1L, results.stream().filter(Result::isErr).count());
            assertEquals(new Revision(1), registry.snapshot().revision());
            assertEquals(1, registry.snapshot().entries().size());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
