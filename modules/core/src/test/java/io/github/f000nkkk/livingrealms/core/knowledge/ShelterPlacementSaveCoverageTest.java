package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterPlacementSaveCoverageTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");

    private static ShelterWorkReservations.AppliedCheckpoint checkpoint(BlockPoint target, BlockPoint source) {
        var intent = new ShelterPlacementIntent(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                new Revision(1), 0, WORLD, target, new NamespacedId("minecraft", "air"), STONE,
                source, 0, STONE, 32, 2);
        return new ShelterWorkReservations.AppliedCheckpoint(intent,
                new ShelterConstructionOrder.Progress(1, 100, ShelterConstructionOrder.Status.READY));
    }

    @Test
    void distinctChunksAndLogicalProgressMustAllBeCoveredByExactCheckpoint() {
        var checkpoint = checkpoint(new BlockPoint(-1, 64, -16), new BlockPoint(16, 64, -17));
        var target = new ShelterPlacementSaveCoverage.Chunk(WORLD, -1, -1);
        var source = new ShelterPlacementSaveCoverage.Chunk(WORLD, 1, -2);
        var wrong = new ShelterPlacementSaveCoverage.Chunk(new NamespacedId("minecraft", "the_nether"), 1, -2);
        var both = Set.of(target, source);
        assertEquals(target, ShelterPlacementSaveCoverage.chunkAt(WORLD, checkpoint.intent().target()));
        assertEquals(source, ShelterPlacementSaveCoverage.chunkAt(WORLD, checkpoint.intent().source()));
        var coverage = new ShelterPlacementSaveCoverage(checkpoint, both, true);
        assertTrue(coverage.covers(checkpoint));
        assertFalse(coverage.covers(new ShelterWorkReservations.AppliedCheckpoint(checkpoint.intent(), checkpoint.progress())));
        assertFalse(new ShelterPlacementSaveCoverage(checkpoint, both, false).covers(checkpoint));
        assertFalse(new ShelterPlacementSaveCoverage(checkpoint, Set.of(target), true).covers(checkpoint));
        assertFalse(new ShelterPlacementSaveCoverage(checkpoint, Set.of(source), true).covers(checkpoint));
        assertFalse(new ShelterPlacementSaveCoverage(checkpoint, Set.of(target, wrong), true).covers(checkpoint));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementSaveCoverage(checkpoint,
                Set.of(target, source, wrong), true));
        var mutable = new java.util.HashSet<>(both);
        var detached = new ShelterPlacementSaveCoverage(checkpoint, mutable, true);
        mutable.clear();
        assertTrue(detached.covers(checkpoint));
    }

    @Test
    void sameChunkNeedsOnlyOneSaveAndRejectsUnrelatedCoverage() {
        var checkpoint = checkpoint(new BlockPoint(0, 64, 15), new BlockPoint(15, 70, 0));
        var chunk = new ShelterPlacementSaveCoverage.Chunk(WORLD, 0, 0);
        var other = new ShelterPlacementSaveCoverage.Chunk(WORLD, 1, 0);
        assertTrue(new ShelterPlacementSaveCoverage(checkpoint, Set.of(chunk), true).covers(checkpoint));
        assertFalse(new ShelterPlacementSaveCoverage(checkpoint, Set.of(), true).covers(checkpoint));
        assertFalse(new ShelterPlacementSaveCoverage(checkpoint, Set.of(chunk, other), true).covers(checkpoint));
        assertThrows(NullPointerException.class, () -> new ShelterPlacementSaveCoverage(null, Set.of(), true));
        assertThrows(NullPointerException.class, () -> new ShelterPlacementSaveCoverage(checkpoint, null, true));
        assertThrows(NullPointerException.class, () -> new ShelterPlacementSaveCoverage.Chunk(null, 0, 0));
        assertThrows(NullPointerException.class, () -> ShelterPlacementSaveCoverage.chunkAt(WORLD, null));
        assertThrows(NullPointerException.class,
                () -> new ShelterPlacementSaveCoverage(checkpoint, Set.of(chunk), true).covers(null));
    }
}
