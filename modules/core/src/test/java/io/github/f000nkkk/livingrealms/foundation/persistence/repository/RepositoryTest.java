package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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

final class RepositoryTest {

    private static final UUID ID = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final String ORIGINAL = "original";
    private static final String UPDATED = "updated";
    private static final Revision FIRST = new Revision(1);
    private static final Revision SECOND = new Revision(2);
    private static final int TIMEOUT_SECONDS = 5;

    @Test
    void createsReplacesAndDeletesWithoutChangingPinnedSnapshots() {
        var repository = new InMemoryRepository<UUID, String>();
        var empty = repository.snapshot();
        assertEquals(Revision.INITIAL, empty.revision());
        assertEquals(0, empty.size());
        assertEquals(ok(none()), repository.find(ID));
        var first = new VersionedEntity<>(ID, ORIGINAL, FIRST);
        assertEquals(ok(first), repository.create(ID, ORIGINAL));
        var pinned = repository.snapshot();
        assertEquals(FIRST, pinned.revision());
        assertEquals(1, pinned.size());
        assertEquals(ok(some(first)), repository.find(ID));
        assertEquals(some(first), pinned.find(ID));
        assertEquals(none(), empty.find(ID));
        assertEquals(ID, first.id());
        assertEquals(ORIGINAL, first.value());
        assertEquals(FIRST, first.revision());
        var second = new VersionedEntity<>(ID, UPDATED, SECOND);
        assertEquals(ok(second), repository.replace(ID, FIRST, UPDATED));
        assertEquals(ok(some(second)), repository.find(ID));
        assertEquals(SECOND, repository.snapshot().revision());
        assertEquals(some(first), pinned.find(ID));
        assertEquals(ok(new Revision(3)), repository.delete(ID, SECOND));
        assertEquals(ok(none()), repository.find(ID));
        assertEquals(0, repository.snapshot().size());
        assertEquals(new Revision(3), repository.snapshot().revision());
        assertEquals(some(first), pinned.find(ID));
        assertEquals(ok(new VersionedEntity<>(ID, ORIGINAL, new Revision(4))), repository.create(ID, ORIGINAL));
        assertEquals(err(new RepositoryRevisionConflict<>(ID, FIRST, new Revision(4))),
                repository.replace(ID, FIRST, UPDATED));
    }

    @Test
    void expectedFailuresNeverPublishState() {
        var repository = new InMemoryRepository<UUID, String>();
        repository.create(ID, ORIGINAL);
        var before = repository.snapshot();
        assertEquals(err(new DuplicateEntity<>(ID)), repository.create(ID, UPDATED));
        assertEquals(err(new EntityNotFound<>(OTHER)), repository.replace(OTHER, FIRST, UPDATED));
        assertEquals(err(new EntityNotFound<>(OTHER)), repository.delete(OTHER, FIRST));
        var conflict = new RepositoryRevisionConflict<>(ID, Revision.INITIAL, FIRST);
        assertEquals(err(conflict), repository.replace(ID, Revision.INITIAL, UPDATED));
        assertEquals(err(conflict), repository.delete(ID, Revision.INITIAL));
        assertSame(before, repository.snapshot());
        assertEquals(ok(some(new VersionedEntity<>(ID, ORIGINAL, FIRST))), repository.find(ID));
    }

    @Test
    void exhaustionNeverWrapsOrPublishesPartialState() {
        var max = new Revision(Long.MAX_VALUE);
        var entity = new VersionedEntity<>(ID, ORIGINAL, max);
        var before = new RepositorySnapshot<>(max, Map.of(ID, entity));
        var repository = new InMemoryRepository<>(before);
        var failure = err(new RepositoryRevisionExhausted<UUID>(max));
        assertEquals(failure, repository.create(OTHER, UPDATED));
        assertEquals(failure, repository.replace(ID, max, UPDATED));
        assertEquals(failure, repository.delete(ID, max));
        assertSame(before, repository.snapshot());
    }

    @Test
    void validatesTrustedArgumentsAndUsesTypedDescriptors() {
        var repository = new InMemoryRepository<UUID, String>();
        assertThrows(NullPointerException.class, () -> new InMemoryRepository<UUID, String>(null));
        assertThrows(NullPointerException.class, () -> new RepositorySnapshot<UUID, String>(null, Map.of()));
        assertThrows(NullPointerException.class, () -> new RepositorySnapshot<UUID, String>(FIRST, null));
        assertThrows(NullPointerException.class, () -> repository.find(null));
        assertThrows(NullPointerException.class, () -> repository.create(null, ORIGINAL));
        assertThrows(NullPointerException.class, () -> repository.create(ID, null));
        assertThrows(NullPointerException.class, () -> repository.replace(ID, FIRST, null));
        assertThrows(NullPointerException.class, () -> repository.replace(ID, null, ORIGINAL));
        assertThrows(NullPointerException.class, () -> repository.replace(null, FIRST, ORIGINAL));
        assertThrows(NullPointerException.class, () -> repository.delete(ID, null));
        assertThrows(NullPointerException.class, () -> repository.delete(null, FIRST));
        assertThrows(NullPointerException.class, () -> new VersionedEntity<>(null, ORIGINAL, FIRST));
        assertThrows(NullPointerException.class, () -> new VersionedEntity<>(ID, null, FIRST));
        assertThrows(NullPointerException.class, () -> new VersionedEntity<>(ID, ORIGINAL, null));
        assertThrows(NullPointerException.class, () -> new DuplicateEntity<>(null));
        assertThrows(NullPointerException.class, () -> new EntityNotFound<>(null));
        assertThrows(NullPointerException.class, () -> new RepositoryRevisionConflict<>(null, FIRST, SECOND));
        assertThrows(NullPointerException.class, () -> new RepositoryRevisionConflict<>(ID, null, SECOND));
        assertThrows(NullPointerException.class, () -> new RepositoryRevisionConflict<>(ID, FIRST, null));
        assertThrows(NullPointerException.class, () -> new RepositoryRevisionExhausted<>(null));
        assertSame(RepositoryErrors.DUPLICATE, new DuplicateEntity<>(ID).descriptor());
        assertSame(RepositoryErrors.NOT_FOUND, new EntityNotFound<>(ID).descriptor());
        assertSame(RepositoryErrors.REVISION_CONFLICT,
                new RepositoryRevisionConflict<>(ID, FIRST, SECOND).descriptor());
        assertSame(RepositoryErrors.REVISION_EXHAUSTED, new RepositoryRevisionExhausted<>(FIRST).descriptor());
    }

    @Test
    @Timeout(20)
    void concurrentWritersCannotOverwriteTheSameExpectedRevision() throws Exception {
        var repository = new InMemoryRepository<UUID, String>();
        repository.create(ID, ORIGINAL);
        var pinned = repository.snapshot();
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var a = pool.submit(() -> {
                ready.countDown();
                start.await();
                return repository.replace(ID, FIRST, UPDATED);
            });
            var b = pool.submit(() -> {
                ready.countDown();
                start.await();
                return repository.replace(ID, FIRST, ORIGINAL);
            });
            assertTrue(ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            start.countDown();
            var results = List.of(a.get(TIMEOUT_SECONDS, TimeUnit.SECONDS), b.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertEquals(1L, results.stream().filter(Result::isOk).count());
            assertEquals(1L, results.stream().filter(Result::isErr).count());
            assertEquals(SECOND, repository.snapshot().revision());
            assertEquals(some(new VersionedEntity<>(ID, ORIGINAL, FIRST)), pinned.find(ID));
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }

    @Test
    void unrelatedEntityChangesDoNotInvalidateItsRevision() {
        var repository = new InMemoryRepository<UUID, String>();
        repository.create(ID, ORIGINAL);
        repository.create(OTHER, UPDATED);
        assertEquals(ok(new VersionedEntity<>(ID, UPDATED, new Revision(3))),
                repository.replace(ID, FIRST, UPDATED));
        assertEquals(2, repository.snapshot().size());
        assertEquals(ok(some(new VersionedEntity<>(OTHER, UPDATED, SECOND))), repository.find(OTHER));
    }
}
