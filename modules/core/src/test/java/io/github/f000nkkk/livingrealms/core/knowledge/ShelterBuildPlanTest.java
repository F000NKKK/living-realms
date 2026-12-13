package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterBuildPlanTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final BlockPoint REFUGE = new BlockPoint(7, 64, 10);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");
    private static final BlockPoint CLOSURE = ORIGIN;
    private static final BlockPoint ACCESS = new BlockPoint(9, 64, 8);

    private static MaterializedShelter blueprint() {
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        return MaterializedShelter.create(shape, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(COBBLE, STONE, Set.of(
                        new NamespacedId("livingrealms", "construction/floor"),
                        new NamespacedId("livingrealms", "construction/wall"),
                        new NamespacedId("livingrealms", "construction/roof")), 96, true)))
                .ok().toOptional().orElseThrow();
    }

    private abstract static class Checks implements ShelterBuildPlan.Checks {
        int approaches;
        int clearances;
        @Override public boolean clear(BlockPoint cell) { clearances++; return true; }
        @Override
        public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                ShelterBuildPlan.Overlay before) {
            approaches++;
            assertFalse(before.placedAt(cell.point()));
            return List.of(stand(cell.point()));
        }
        @Override
        public boolean canReturn(BlockPoint stand, BlockPoint refuge, ShelterBuildPlan.Overlay after) {
            return true;
        }
    }

    private static BlockPoint stand(BlockPoint point) {
        return new BlockPoint(point.x(), point.y(), point.z() + 1);
    }

    @Test
    void continuingApproachStartsWhereTheWorkerLastPlacedAndKeepsTheSameRefuge() {
        var model = blueprint();
        var initial = new BlockPoint(14, 64, 10);
        var starts = new ArrayList<BlockPoint>();
        var escapes = new ArrayList<BlockPoint>();
        var checks = new Checks() {
            @Override
            public List<BlockPoint> reachableStands(BlockPoint from, MaterializedShelter.Cell cell,
                    ShelterBuildPlan.Overlay before) {
                starts.add(from);
                return super.reachableStands(from, cell, before);
            }

            @Override
            public boolean canReturn(BlockPoint stand, BlockPoint refuge, ShelterBuildPlan.Overlay after) {
                escapes.add(refuge);
                return true;
            }
        };
        var order = ShelterBuildPlan.search(model, initial, REFUGE, 512,
                new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES), checks, cell -> 0).ok().toOptional().orElseThrow();
        assertEquals(96, order.size());
        assertEquals(initial, starts.getFirst());
        for (int i = 1; i < order.size(); i++) assertEquals(order.get(i - 1).stance(), starts.get(i));
        assertEquals(order.size(), escapes.size());
        assertTrue(escapes.stream().allMatch(REFUGE::equals));
    }

    @Test
    void calculatesOnlyTheSelectedCubeAndKeepsCanonicalCellIndices() {
        var model = blueprint();
        var cube = new Cuboid(new BlockPoint(11, 67, 11), new BlockPoint(12, 68, 12));
        var verified = new HashSet<BlockPoint>();
        var memory = new MemoryBudget(2000); // Fits eight cells, not the complete house.
        var checks = new Checks() {
            @Override public boolean clear(BlockPoint cell) {
                assertTrue(cube.contains(cell), () -> "Unexpected other-section read: " + cell);
                assertTrue(verified.add(cell));
                return true;
            }
            @Override
            public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                    ShelterBuildPlan.Overlay before) {
                assertEquals(8, verified.size()); // Clearance is checked before any placements.
                assertTrue(cube.contains(cell.point()));
                return List.of(new BlockPoint(cell.point().x(), cell.point().y() + 1, cell.point().z()));
            }
        };
        var section = ShelterBuildPlan.searchSection(model, cube, REFUGE, 512, memory, checks)
                .ok().toOptional().orElseThrow();
        assertEquals(cube, section.cube());
        assertEquals(REFUGE, section.refuge());
        assertEquals(List.of(93, 94, 98, 99, 118, 119, 123, 124).stream()
                .map(index -> model.cellAt(index).point()).collect(java.util.stream.Collectors.toSet()), verified);
        assertEquals(List.of(94, 98, 99, 118, 119, 123, 124),
                section.order().stream().map(ShelterBuildPlan.Placement::cellIndex).toList());
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void geometricBoundaryAndBudgetRefusalsNeverPublishACubePrefix() {
        var model = blueprint();
        var badShape = new Cuboid(ORIGIN, new BlockPoint(9, 64, 9));
        var edgeCube = new Cuboid(new BlockPoint(12, 68, 12), new BlockPoint(13, 69, 13));
        var neverRead = new Checks() {
            @Override public boolean clear(BlockPoint cell) { return fail("expected refusal before reading terrain"); }
        };
        assertTrue(ShelterBuildPlan.searchSection(model, badShape, REFUGE, 512, new MemoryBudget(2000), neverRead)
                .isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        assertTrue(ShelterBuildPlan.searchSection(model, edgeCube, ORIGIN, 512, new MemoryBudget(2000), neverRead)
                .isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        assertTrue(ShelterBuildPlan.searchSection(model, edgeCube, REFUGE, 512, new MemoryBudget(0), neverRead)
                .isErrAnd(ShelterBuildPlan.Failure.MEMORY_REFUSED::equals));
        var memory = new MemoryBudget(2000);
        var checks = new Checks() {
            @Override public boolean clear(BlockPoint cell) {
                assertEquals(new BlockPoint(12, 68, 12), cell);
                clearances++;
                return true;
            }
        };
        assertTrue(ShelterBuildPlan.searchSection(model, edgeCube, REFUGE, 1, memory, checks)
                .isErrAnd(ShelterBuildPlan.Failure.SEARCH_LIMIT::equals));
        assertEquals(1, checks.clearances);
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void rejectsMisalignedOrUnreachableSectionsWithoutConsultingTerrain() {
        var model = blueprint();
        var cube = new Cuboid(new BlockPoint(8, 67, 8), new BlockPoint(9, 68, 9));
        var checks = new Checks() {
            @Override public boolean clear(BlockPoint cell) { return fail("invalid section cannot read terrain"); }
        };
        var memory = new MemoryBudget(2500);
        for (var invalid : List.of(
                new Cuboid(ORIGIN, new BlockPoint(20, 76, 20)),
                new Cuboid(ORIGIN, new BlockPoint(9, 65, 10)),
                new Cuboid(new BlockPoint(19, 67, 8), new BlockPoint(20, 68, 9)),
                new Cuboid(new BlockPoint(8, 70, 8), new BlockPoint(9, 71, 9)),
                new Cuboid(new BlockPoint(8, 67, 19), new BlockPoint(9, 68, 20)))) {
            assertTrue(ShelterBuildPlan.searchSection(model, invalid, REFUGE, 512, memory, checks)
                    .isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        }
        for (var feet : List.of(cube.min(), new BlockPoint(8, 66, 8), new BlockPoint(7, Integer.MAX_VALUE, 8),
                new BlockPoint(10, 67, 10))) {
            // Last case: feet on planned clearance, but the future roof intersects the head.
            assertTrue(ShelterBuildPlan.searchSection(model, cube, feet, 512, memory, checks)
                    .isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        }
        for (int attempts : new int[]{0, ShelterBuildPlan.MAX_ATTEMPTS + 1}) {
            assertTrue(ShelterBuildPlan.searchSection(model, cube, REFUGE, attempts, memory, checks)
                    .isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void calculatingAnIndependentCubeDoesNotWaitForGameplayOnTheOwner() throws Exception {
        var model = blueprint();
        var edge = new BlockPoint(12, 68, 12);
        var target = new Cuboid(edge, new BlockPoint(13, 69, 13));
        var budget = new MemoryBudget(2000);
        var owner = Thread.currentThread();
        var ready = new java.util.concurrent.CountDownLatch(1);
        var continueSearch = new java.util.concurrent.CountDownLatch(1);
        var flight = new io.github.f000nkkk.livingrealms.foundation.async.SingleFlight<
                io.github.f000nkkk.livingrealms.foundation.types.Result<ShelterBuildPlan.Section, ShelterBuildPlan.Failure>>();
        var checks = new Checks() {
            @Override public boolean clear(BlockPoint point) {
                assertNotSame(owner, Thread.currentThread());
                assertEquals(edge, point);
                ready.countDown();
                try {
                    assertTrue(continueSearch.await(5, java.util.concurrent.TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
                return true;
            }
        };
        assertTrue(flight.submit(() -> ShelterBuildPlan.searchSection(model, target, REFUGE, 512, budget, checks)));
        try {
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(flight.poll().isNone());
            assertFalse(flight.submit(() -> fail("bounded to one detached job")));
            // The owner can continue operating on another section while this job is in progress.
            assertEquals(ORIGIN, model.cellAt(0).point());
            assertNotEquals(ORIGIN, target.min());
        } finally {
            continueSearch.countDown();
        }
        var result = flight.await().toOptional().orElseThrow().ok().toOptional().orElseThrow();
        assertEquals(List.of(new ShelterBuildPlan.Placement(124, stand(edge))), result.order());
        assertTrue(flight.poll().isNone());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void backtracksInsteadOfSealingTheOnlyRouteNeededByTheNextAction() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        var rejected = new ArrayList<BlockPoint>();
        var overlay = new ArrayList<ShelterBuildPlan.Overlay>();
        var checks = new Checks() {
            @Override
            public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                    ShelterBuildPlan.Overlay before) {
                var stands = super.reachableStands(refuge, cell, before);
                if (before.placedAt(CLOSURE) && !before.placedAt(ACCESS)) {
                    rejected.add(cell.point());
                    return List.of();
                }
                if (cell.point().equals(CLOSURE)) overlay.add(before);
                return stands;
            }
        };
        var order = ShelterBuildPlan.search(model, REFUGE, 512, budget, checks).ok().toOptional().orElseThrow();
        assertEquals(96, order.size());
        assertFalse(rejected.isEmpty());
        assertEquals(model.cellCount(), checks.clearances);
        assertEquals(1, order.getFirst().cellIndex());
        assertEquals(0, order.get(1).cellIndex());
        var indices = new HashSet<Integer>();
        for (var placement : order) {
            var cell = model.cellAt(placement.cellIndex());
            assertTrue(cell.block().isSome());
            assertTrue(indices.add(placement.cellIndex()));
            assertEquals(stand(cell.point()), placement.stance());
        }
        assertFalse(overlay.getFirst().placedAt(CLOSURE));
        assertFalse(overlay.getFirst().placedAt(ACCESS));
        assertTrue(overlay.getLast().placedAt(ACCESS));
        assertThrows(UnsupportedOperationException.class, () -> order.removeFirst());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void testsReturnWithTheCandidatePresentAndTriesAnAlternativeWorkingStand() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        var other = new BlockPoint(7, 64, 8);
        var checks = new Checks() {
            @Override
            public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                    ShelterBuildPlan.Overlay before) {
                var normal = super.reachableStands(refuge, cell, before);
                if (cell.point().equals(CLOSURE)) {
                    return List.of(cell.point(), stand(cell.point()), other);
                }
                return normal;
            }
            @Override
            public boolean canReturn(BlockPoint stance, BlockPoint refuge, ShelterBuildPlan.Overlay after) {
                if (stance.equals(stand(CLOSURE)) || stance.equals(other)) {
                    assertTrue(after.placedAt(CLOSURE));
                    return stance.equals(other);
                }
                return true;
            }
        };
        var order = ShelterBuildPlan.search(model, REFUGE, 512, budget, checks).ok().toOptional().orElseThrow();
        assertEquals(96, order.size());
        assertEquals(new ShelterBuildPlan.Placement(0, other), order.getFirst());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void refusesToReturnAnUnfinishedScheduleWhenSearchIsTooExpensiveOrClearanceIsUnknown() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        var ordinary = new Checks() {};
        assertEquals(ShelterBuildPlan.Failure.SEARCH_LIMIT,
                ShelterBuildPlan.search(model, REFUGE, 2, budget, ordinary).err().toOptional().orElseThrow());
        assertEquals(1, ordinary.approaches);
        var unknown = new Checks() {
            @Override public boolean clear(BlockPoint cell) { return false; }
        };
        assertEquals(ShelterBuildPlan.Failure.CLEARANCE_UNVERIFIED,
                ShelterBuildPlan.search(model, REFUGE, 512, budget, unknown).err().toOptional().orElseThrow());
        assertEquals(0, unknown.approaches);
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void failsClosedForAnUnsafeSiteAndReleasesMemoryOnReaderException() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        var blocked = new Checks() {
            @Override
            public boolean canReturn(BlockPoint stance, BlockPoint refuge, ShelterBuildPlan.Overlay after) {
                return false;
            }
        };
        assertEquals(ShelterBuildPlan.Failure.NO_SCHEDULE,
                ShelterBuildPlan.search(model, REFUGE, 512, budget, blocked).err().toOptional().orElseThrow());
        assertEquals(96, blocked.approaches);
        var untouched = new Checks() {};
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildPlan.search(model, ORIGIN, 512, budget, untouched).err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildPlan.search(model, REFUGE, 0, budget, untouched).err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildPlan.search(model, REFUGE, ShelterBuildPlan.MAX_ATTEMPTS + 1, budget,
                        untouched).err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.MEMORY_REFUSED,
                ShelterBuildPlan.search(model, REFUGE, 512, new MemoryBudget(0), untouched).err()
                        .toOptional().orElseThrow());
        assertEquals(0, untouched.clearances);
        var broken = new Checks() {
            @Override public boolean clear(BlockPoint cell) { throw new IllegalStateException("unknown"); }
        };
        assertThrows(IllegalStateException.class, () -> ShelterBuildPlan.search(model, REFUGE, 512, budget, broken));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void preflightRejectsLatePermanentObstructionBeforeSearchingAndRefugeBodyInsidePlan() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        var last = model.cellAt(model.cellCount() - 1).point();
        var checks = new Checks() {
            @Override public boolean clear(BlockPoint cell) {
                clearances++;
                return !cell.equals(last);
            }
        };
        assertEquals(ShelterBuildPlan.Failure.CLEARANCE_UNVERIFIED,
                ShelterBuildPlan.search(model, REFUGE, 512, budget, checks).err().toOptional().orElseThrow());
        assertEquals(model.cellCount(), checks.clearances);
        assertEquals(0, checks.approaches);
        var untouched = new Checks() {};
        for (var refuge : List.of(new BlockPoint(8, 63, 8), new BlockPoint(7, Integer.MAX_VALUE, 10))) {
            assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                    ShelterBuildPlan.search(model, refuge, 512, budget, untouched).err().toOptional().orElseThrow());
        }
        assertEquals(0, untouched.clearances);
        assertThrows(NullPointerException.class, () -> ShelterBuildPlan.search(null, REFUGE, 512, budget, untouched));
        assertThrows(NullPointerException.class, () -> ShelterBuildPlan.search(model, null, 512, budget, untouched));
        assertThrows(NullPointerException.class, () -> ShelterBuildPlan.search(model, REFUGE, 512, null, untouched));
        assertThrows(NullPointerException.class, () -> ShelterBuildPlan.search(model, REFUGE, 512, budget, null));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void invalidStandingHeightAndExistingSolidBodyAreNotPassedToReturnReader() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        var checks = new Checks() {
            @Override
            public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                    ShelterBuildPlan.Overlay before) {
                // Only invalid body positions; the valid near-cell candidate
                // is used solely to advance the first cell.
                if (cell.point().equals(CLOSURE)) return List.of(new BlockPoint(7, 64, 8));
                if (!before.placedAt(CLOSURE)) return List.of();
                return List.of(new BlockPoint(8, 63, 8), CLOSURE, cell.point(),
                        new BlockPoint(8, Integer.MAX_VALUE, 8));
            }
            @Override
            public boolean canReturn(BlockPoint stand, BlockPoint refuge, ShelterBuildPlan.Overlay after) {
                assertEquals(new BlockPoint(7, 64, 8), stand);
                return true;
            }
        };
        assertTrue(ShelterBuildPlan.search(model, REFUGE, 512, budget, checks).isErr());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsMalformedStanceListsAndBoundsBothKindsOfRouteProbe() {
        var model = blueprint();
        var budget = new MemoryBudget(ShelterBuildPlan.SCRATCH_BYTES);
        for (var invalid : java.util.Arrays.<List<BlockPoint>>asList(null,
                java.util.Collections.nCopies(ShelterBuildPlan.MAX_STANDS_PER_CELL + 1, REFUGE),
                java.util.Arrays.asList((BlockPoint) null))) {
            var checks = new Checks() {
                @Override
                public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                        ShelterBuildPlan.Overlay before) {
                    return invalid;
                }
            };
            assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                    ShelterBuildPlan.search(model, REFUGE, 512, budget, checks).err().toOptional().orElseThrow());
        }
        var counted = new int[1];
        var checks = new Checks() {
            @Override
            public List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell,
                    ShelterBuildPlan.Overlay before) {
                approaches++;
                return List.of(new BlockPoint(8, 63, 8), new BlockPoint(12, 64, 8),
                        new BlockPoint(8, 64, 7), new BlockPoint(7, 64, 8), stand(cell.point()));
            }
            @Override
            public boolean canReturn(BlockPoint stance, BlockPoint refuge, ShelterBuildPlan.Overlay after) {
                counted[0]++;
                assertNotEquals(new BlockPoint(8, 63, 8), stance, "head would occupy the placement");
                assertNotEquals(new BlockPoint(12, 64, 8), stance, "stand is beyond reach");
                return false;
            }
        };
        assertEquals(ShelterBuildPlan.Failure.SEARCH_LIMIT,
                ShelterBuildPlan.search(model, REFUGE, 3, budget, checks).err().toOptional().orElseThrow());
        assertEquals(1, checks.approaches);
        assertEquals(2, counted[0]);
        assertEquals(0, budget.reservedBytes());
    }

}
