package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RepositoryPropertyTest {

    private static final UUID ID = new UUID(0, 1);

    @Property(tries = 1000, seed = "20261222")
    void replacementPreservesOldSnapshotAndAdvancesRevision(@ForAll int original, @ForAll int updated) {
        var repository = new InMemoryRepository<UUID, Integer>();
        repository.create(ID, original);
        var pinned = repository.snapshot();
        var first = new Revision(1);
        var second = new Revision(2);
        assertEquals(ok(new VersionedEntity<>(ID, updated, second)), repository.replace(ID, first, updated));
        assertEquals(some(new VersionedEntity<>(ID, original, first)), pinned.find(ID));
        assertEquals(ok(some(new VersionedEntity<>(ID, updated, second))), repository.find(ID));
    }
}
