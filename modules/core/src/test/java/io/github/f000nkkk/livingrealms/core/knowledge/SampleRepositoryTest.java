package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SampleRepositoryTest {

    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());
    private static final SampleBlockState BRICK = new SampleBlockState(new NamespacedId("test", "brick"), Map.of());
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));

    private static BlockSample sample(UUID id, long revision, SampleBlockState state, MemoryBudget budget) {
        var source = new SpatialZone(id, OWNER, new ZoneDefinition(WORLD, ROAD, BOUNDS),
                new Revision(revision), new Revision(1), new Revision(revision));
        return BlockSample.capture(source, (x, y, z) -> some(state), 2, 1, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void replacementAndRefusalPreserveOwnershipAndReleaseBudget() {
        var budget = new MemoryBudget(32);
        try (var repository = new SampleRepository(1)) {
            assertTrue(repository.find(FIRST).isOkAnd(value -> value.isNone()));
            assertTrue(repository.stateAt(FIRST, 0).isNone());
            var first = sample(FIRST, 2, STONE, budget);
            assertTrue(repository.store(first).isOkAnd(first.source()::equals));
            var metadata = repository.find(FIRST).unwrapOrElse(error -> { throw new AssertionError(error); })
                    .unwrapOrElse(() -> { throw new AssertionError(); });
            assertEquals(FIRST, metadata.id());
            assertEquals(new Revision(2), metadata.revision());
            assertEquals(first.source(), metadata.value());
            assertTrue(repository.stateAt(FIRST, 0).isSomeAnd(STONE::equals));
            assertTrue(repository.stateAt(FIRST, -1).isNone());
            assertTrue(repository.stateAt(FIRST, 2).isNone());
            for (long revision : new long[]{1, 2}) {
                try (var stale = sample(FIRST, revision, BRICK, budget)) {
                    assertTrue(repository.store(stale).isErrAnd(SampleRepository.StoreError.STALE_REVISION::equals));
                    assertEquals(BRICK, stale.stateAt(0));
                }
            }
            try (var overflow = sample(SECOND, 3, BRICK, budget)) {
                assertTrue(repository.store(overflow).isErrAnd(SampleRepository.StoreError.CAPACITY::equals));
                assertEquals(BRICK, overflow.stateAt(0));
            }
            assertEquals(8L, budget.reservedBytes());
            assertTrue(repository.store(sample(FIRST, 3, BRICK, budget)).isOk());
            assertThrows(IllegalStateException.class, () -> first.stateAt(0));
            assertTrue(repository.stateAt(FIRST, 1).isSomeAnd(BRICK::equals));
            assertEquals(8L, budget.reservedBytes());
            assertEquals(new Revision(2), metadata.revision());
            assertFalse(repository.remove(SECOND));
            assertTrue(repository.remove(FIRST));
            assertFalse(repository.remove(FIRST));
            assertEquals(0L, budget.reservedBytes());
            assertTrue(repository.store(sample(SECOND, 4, STONE, budget)).isOk());
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    @Test
    void ownerAndClosedGuardsAndErrorDescriptors() throws InterruptedException {
        var budget = new MemoryBudget(8);
        var repository = new SampleRepository(1);
        assertThrows(IllegalArgumentException.class, () -> new SampleRepository(0));
        assertThrows(NullPointerException.class, () -> repository.store(null));
        assertThrows(NullPointerException.class, () -> repository.find(null));
        assertThrows(NullPointerException.class, () -> repository.stateAt(null, 0));
        assertThrows(NullPointerException.class, () -> repository.remove(null));
        var closedSample = sample(FIRST, 2, STONE, budget);
        closedSample.close();
        assertThrows(IllegalStateException.class, () -> repository.store(closedSample));
        var failures = new AtomicInteger();
        var worker = new Thread(() -> {
            try {
                repository.close();
            } catch (IllegalStateException expected) {
                failures.incrementAndGet();
            }
        });
        worker.start();
        worker.join();
        assertEquals(1, failures.get());
        assertTrue(repository.store(sample(FIRST, 3, STONE, budget)).isOk());
        repository.close();
        repository.close();
        assertEquals(0L, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> repository.find(FIRST));
        assertThrows(IllegalStateException.class, () -> repository.stateAt(FIRST, 0));
        assertThrows(IllegalStateException.class, () -> repository.remove(FIRST));
        assertThrows(IllegalStateException.class, () -> repository.store(closedSample));
        assertEquals(LivingRealmsCore.MOD_ID + ":knowledge/capacity",
                SampleRepository.StoreError.CAPACITY.descriptor().code().value());
        assertEquals(LivingRealmsCore.MOD_ID + ":knowledge/stale_revision",
                SampleRepository.StoreError.STALE_REVISION.descriptor().code().value());
    }
}
