package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterSequencePreflightTest {
    private static final BlockPoint ORIGIN = new BlockPoint(0, 64, 0);
    private static final BlockPoint START = new BlockPoint(-1, 64, 0);
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-8, 58, -8), new BlockPoint(12, 76, 12));

    private static MaterializedShelter plan() {
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, TERRITORY).ok().toOptional().orElseThrow();
        var family = new NamespacedId("livingrealms", "material/mineral");
        var pref = new MaterializedShelter.Preference(family, Set.of());
        var tags = Set.of(new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof"));
        return MaterializedShelter.create(shape, pref, pref, pref, List.of(
                new ConstructionPalette.Candidate(new NamespacedId("minecraft", "stone"), family, tags, 96, true)))
                .ok().toOptional().orElseThrow();
    }

    private static ShelterSequencePreflight.Terrain terrain(java.util.function.Predicate<BlockPoint> clear,
            java.util.function.Predicate<BlockPoint> stand, CitizenPathSearch.Reader edge) {
        return new ShelterSequencePreflight.Terrain() {
            @Override public boolean clear(BlockPoint point) { return clear.test(point); }
            @Override public boolean stand(BlockPoint point) { return stand.test(point); }
            @Override public CitizenPathSearch.Edge edge(BlockPoint from, BlockPoint to) { return edge.read(from, to); }
        };
    }

    @Test
    void completeSyntheticRouteVerifiesAllCellsAndReturnsAnOutsideRefuge() {
        var plan = plan();
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var fixture = new Cuboid(new BlockPoint(-2, 62, -2), new BlockPoint(4, 70, 5));
        var reads = new java.util.HashSet<BlockPoint>();
        // Synthetic directed terrain oracle, not a claim that this geometry
        // represents real Minecraft support or climbing behavior.
        var model = terrain(p -> reads.add(p), p -> true,
                (from, to) -> fixture.contains(to)
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        var report = ShelterSequencePreflight.verify(plan, TERRITORY, fixture.min(), budget, model)
                .ok().toOptional().orElseThrow();
        assertEquals(plan.cellCount(), report.verifiedCells());
        assertEquals(new BlockPoint(3, 69, 2), report.exit());
        assertEquals(plan.cellCount(), reads.size());
        assertFalse(plan.bounds().contains(report.exit()));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void invalidTerritoryAndUnsupportedStartNeverInspectFootprint() {
        var plan = plan();
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var never = terrain(p -> fail("invalid start must not read targets"), p -> false,
                (from, to) -> fail("invalid start must not route"));
        for (var bounds : List.of(
                new Cuboid(new BlockPoint(1, 58, -8), TERRITORY.max()),
                new Cuboid(TERRITORY.min(), new BlockPoint(3, 76, 12)))) {
            assertEquals(ShelterSequencePreflight.Cause.INVALID_START,
                    ShelterSequencePreflight.verify(plan, bounds, START, budget, never)
                            .err().toOptional().orElseThrow().cause());
        }
        for (var start : List.of(new BlockPoint(-9, 64, 0), new BlockPoint(-1, 58, 0),
                new BlockPoint(-1, 76, 0), new BlockPoint(0, 63, 0), START)) {
            assertEquals(ShelterSequencePreflight.Cause.INVALID_START,
                    ShelterSequencePreflight.verify(plan, TERRITORY, start, budget, never)
                            .err().toOptional().orElseThrow().cause());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsLateObstructionBeforeAnyRouteOrPlacement() {
        var plan = plan();
        var reads = new java.util.ArrayList<BlockPoint>();
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var last = plan.cellAt(plan.cellCount() - 1).point();
        var refusal = ShelterSequencePreflight.verify(plan, TERRITORY, START, budget,
                terrain(p -> { reads.add(p); return !p.equals(last); }, p -> p.equals(START),
                        (from, to) -> fail("whole footprint must be checked first")));
        assertEquals(new ShelterSequencePreflight.Failure(plan.cellCount() - 1,
                ShelterSequencePreflight.Cause.NOT_CLEAR), refusal.err().toOptional().orElseThrow());
        assertEquals(plan.cellCount(), reads.size());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void invalidStartAndUnavailableRetreatRefuseWithoutWorldMutation() {
        var plan = plan();
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var noEdges = terrain(p -> true, p -> true, (from, to) -> CitizenPathSearch.Edge.UNAVAILABLE);
        assertEquals(new ShelterSequencePreflight.Failure(0, ShelterSequencePreflight.Cause.INVALID_START),
                ShelterSequencePreflight.verify(plan, TERRITORY, ORIGIN, budget, noEdges).err().toOptional().orElseThrow());
        assertEquals(new ShelterSequencePreflight.Failure(0, ShelterSequencePreflight.Cause.NO_RETREAT),
                ShelterSequencePreflight.verify(plan, TERRITORY, START, budget, noEdges).err().toOptional().orElseThrow());
        var distant = new BlockPoint(-8, 64, -8);
        assertEquals(new ShelterSequencePreflight.Failure(0, ShelterSequencePreflight.Cause.NO_STAND),
                ShelterSequencePreflight.verify(plan, TERRITORY, distant, budget, noEdges).err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void flatNaturalTerrainCannotCompleteTheRoofAndNeverCreditsPlacedBlocksAsSupport() {
        var plan = plan();
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var flat = terrain(p -> true, p -> p.y() == 64,
                (from, to) -> from.y() == 64 && to.y() == 64
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        var failure = ShelterSequencePreflight.verify(plan, TERRITORY, START, budget, flat)
                .err().toOptional().orElseThrow();
        assertTrue(failure.cell() > 0);
        assertTrue(failure.cell() < plan.cellCount());
        assertEquals(ShelterSequencePreflight.Cause.NO_STAND, failure.cause());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void retreatCannotLeaveTerritoryOrUseAnUnadmittedStance() {
        var plan = plan();
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var clipped = new Cuboid(new BlockPoint(-1, 63, 0), TERRITORY.max());
        var inspected = new java.util.HashSet<BlockPoint>();
        var model = terrain(p -> true, p -> {
            assertTrue(clipped.contains(p));
            assertTrue(p.y() > clipped.min().y() && p.y() < clipped.max().y());
            assertFalse(plan.bounds().contains(p));
            assertFalse(plan.bounds().contains(new BlockPoint(p.x(), p.y() + 1, p.z())));
            inspected.add(p);
            return p.equals(START);
        }, (from, to) -> fail("no other stance was admitted"));
        assertEquals(new ShelterSequencePreflight.Failure(0, ShelterSequencePreflight.Cause.NO_RETREAT),
                ShelterSequencePreflight.verify(plan, clipped, START, budget, model)
                        .err().toOptional().orElseThrow());
        assertTrue(inspected.contains(new BlockPoint(-1, 64, 1)));
        assertEquals(0, budget.reservedBytes());
    }


    @Test
    void rejectsStartInsidePlanEvenWhenTerrainWouldAdmitIt() {
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var model = terrain(p -> fail("invalid start must not inspect footprint"),
                p -> fail("inside-plan stance must not be queried"),
                (from, to) -> fail("invalid start must not route"));
        assertEquals(new ShelterSequencePreflight.Failure(0, ShelterSequencePreflight.Cause.INVALID_START),
                ShelterSequencePreflight.verify(plan(), TERRITORY, ORIGIN, budget, model)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void refusedScratchAdmissionDoesNotLeakMemoryOrReadEdges() {
        var budget = new MemoryBudget(1);
        var model = terrain(p -> true, p -> true,
                (from, to) -> fail("refused search must not read edges"));
        var distant = new BlockPoint(-8, 64, -8);
        assertEquals(new ShelterSequencePreflight.Failure(0, ShelterSequencePreflight.Cause.NO_STAND),
                ShelterSequencePreflight.verify(plan(), TERRITORY, distant, budget, model)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }
}
