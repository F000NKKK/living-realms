package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterWorkReservationsTest {
    private static final UUID HOME = new UUID(0, 100);
    private static final Revision APPROVAL = new Revision(1);
    private static final BlockPoint ORIGIN = new BlockPoint(3, 64, 5);
    private static final NamespacedId BLOCK = new NamespacedId("minecraft", "stone");
    private static final NamespacedId ITEM = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId FAMILY = new NamespacedId("livingrealms", "material/mineral");

    private static UUID id(int value) { return new UUID(0, value); }

    // Stock-only tests use independent dimensions so geometry cannot mask
    // worker, capacity or material-admission failures.
    private static NamespacedId dimensionFor(UUID order) {
        return order.equals(id(1)) ? new NamespacedId("minecraft", "overworld")
                : new NamespacedId("livingrealms", "test/" + order);
    }

    private static MaterializedShelter plan() {
        return planAt(ORIGIN);
    }

    private static MaterializedShelter planAt(BlockPoint origin) {
        var shape = ShelterPlan.create(origin, 5, 5, 3, new Cuboid(origin,
                new BlockPoint(origin.x() + 4, origin.y() + 4, origin.z() + 4)))
                .ok().toOptional().orElseThrow();
        var pref = new MaterializedShelter.Preference(FAMILY, Set.of());
        var candidate = new ConstructionPalette.Candidate(BLOCK, FAMILY, Set.of(
                new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof")), 96, true);
        return MaterializedShelter.create(shape, pref, pref, pref, List.of(candidate)).ok().toOptional().orElseThrow();
    }

    private static ShelterMaterialRequirements requirements() {
        return requirements(plan());
    }

    private static ShelterMaterialRequirements requirements(MaterializedShelter plan) {
        var budget = new MemoryBudget(64);
        var result = ShelterMaterialRequirements.resolve(plan, state -> {
            assertEquals(new SampleBlockState(BLOCK, java.util.Map.of()), state);
            return some(new PlacementMaterialDemand.Cost(ITEM, 2));
        }, budget).ok().toOptional().orElseThrow();
        assertEquals(0, budget.reservedBytes());
        assertEquals(List.of(new PlacementMaterialDemand.ItemCount(ITEM, 192)), result.demand());
        return result;
    }

    @Test
    void detachedBarrelStockCanAdmitAReservationWithoutSpendingPhysicalStock() {
        var req = requirements();
        assertEquals(new Cuboid(ORIGIN, new BlockPoint(7, 68, 9)), req.plan().bounds());
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES + 32);
        var fullStack = new StorageStockSnapshot.Slot(ITEM, 64, StorageStockSnapshot.Role.STORAGE);
        var partialStack = new StorageStockSnapshot.Slot(ITEM, 63, StorageStockSnapshot.Role.STORAGE);
        var enough = StorageStockSnapshot.capture(List.of(fullStack, fullStack, fullStack), budget)
                .ok().toOptional().orElseThrow();
        var shortage = StorageStockSnapshot.capture(List.of(fullStack, fullStack, partialStack), budget)
                .ok().toOptional().orElseThrow();
        assertEquals(0, budget.reservedBytes());
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, shortage).isErr());
            assertEquals(0, work.reserved(ITEM));
            assertTrue(work.progress(id(1)).isNone());

            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, enough).isOk());
            assertEquals(192, work.reserved(ITEM));
            assertEquals(some(192), enough.available(ITEM));
            assertEquals(0, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void debitInvariantAndMultipleDistinctItemClaims() {
        assertEquals(0, ShelterWorkReservations.subtractClaim(2, 2));
        assertEquals(3, ShelterWorkReservations.subtractClaim(5, 2));
        assertThrows(IllegalStateException.class, () -> ShelterWorkReservations.subtractClaim(1, 2));
        assertThrows(IllegalStateException.class, () -> ShelterWorkReservations.subtractClaim(2, 0));
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, new Cuboid(ORIGIN, new BlockPoint(7, 68, 9)))
                .ok().toOptional().orElseThrow();
        var other = new NamespacedId("minecraft", "andesite");
        var pref = new MaterializedShelter.Preference(FAMILY, Set.of());
        var tags = Set.of(new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof"));
        var plan = MaterializedShelter.create(shape, pref, pref, pref, List.of(
                new ConstructionPalette.Candidate(BLOCK, FAMILY, tags, 96, true),
                new ConstructionPalette.Candidate(other, FAMILY, tags, 96, true)))
                .ok().toOptional().orElseThrow();
        var req = ShelterMaterialRequirements.resolve(plan, state -> some(new PlacementMaterialDemand.Cost(state.block(), 1)),
                new MemoryBudget(64)).ok().toOptional().orElseThrow();
        assertEquals(2, req.demand().size());
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(96)).isOk());
            for (int i = 0; i < plan.cellCount(); i++) {
                assertTrue(work.advance(id(1), id(11), APPROVAL, plan.cellAt(i).point(),
                        (step, cost) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            }
            assertEquals(0, work.reserved(BLOCK));
            assertEquals(0, work.reserved(other));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void preflightDoesNotDebitAndMatchesTheLaterCommit() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.preview(id(1), id(11), APPROVAL, ORIGIN)
                    .isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> {
                assertTrue(work.preview(id(1), id(11), APPROVAL, ORIGIN)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return some(192);
            }).isOk());
            assertTrue(work.preview(id(1), id(12), APPROVAL, ORIGIN)
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                            ShelterConstructionOrder.Failure.WRONG_WORKER))));
            for (int i = 0; i < req.plan().cellCount(); i++) {
                var standing = req.plan().cellAt(i).point();
                int before = work.reserved(ITEM);
                var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                assertEquals(i, pending.step().index());
                assertEquals(before, work.reserved(ITEM));
                assertEquals(pending, work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow());
                assertTrue(work.advancePrepared(pending, id(11), APPROVAL, standing, (step, cost) -> {
                    assertEquals(pending.step(), step);
                    assertEquals(pending.cost(), cost);
                    return ShelterConstructionOrder.Outcome.COMMITTED;
                }).isOk());
            }
            assertEquals(0, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void routingTargetFollowsExactWorkerApprovalDimensionAndCursorWithoutDebiting() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var dimension = dimensionFor(id(1));
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.routingTarget(id(1), id(11), APPROVAL, dimension)
                    .isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimension, req, item -> {
                assertTrue(work.routingTarget(id(1), id(11), APPROVAL, dimension)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return some(192);
            }).isOk());
            assertTrue(work.routingTarget(id(1), id(11), APPROVAL, dimensionFor(id(2)))
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            assertEquals(new ShelterWorkReservations.StepRejected(ShelterConstructionOrder.Failure.WRONG_WORKER),
                    work.routingTarget(id(1), id(12), APPROVAL, dimension).err().toOptional().orElseThrow());
            assertEquals(new ShelterWorkReservations.StepRejected(ShelterConstructionOrder.Failure.STALE_APPROVAL),
                    work.routingTarget(id(1), id(11), new Revision(2), dimension).err().toOptional().orElseThrow());
            assertThrows(NullPointerException.class, () -> work.routingTarget(null, id(11), APPROVAL, dimension));
            assertThrows(NullPointerException.class, () -> work.routingTarget(id(1), null, APPROVAL, dimension));
            assertThrows(NullPointerException.class, () -> work.routingTarget(id(1), id(11), null, dimension));
            assertThrows(NullPointerException.class, () -> work.routingTarget(id(1), id(11), APPROVAL, null));

            for (int i = 0; i < req.plan().cellCount(); i++) {
                var cell = req.plan().cellAt(i);
                int before = work.reserved(ITEM);
                var target = work.routingTarget(id(1), id(11), APPROVAL, dimension).ok().toOptional().orElseThrow();
                assertEquals(req.plan().bounds(), target.footprint());
                assertEquals(i, target.pending().step().index());
                assertEquals(cell, target.pending().step().cell());
                assertEquals(req.costAt(i), target.pending().cost());
                assertTrue(work.preview(id(1), id(11), APPROVAL, new BlockPoint(-100, 64, -100))
                        .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                                ShelterConstructionOrder.Failure.OUT_OF_REACH))));
                assertEquals(before, work.reserved(ITEM));
                assertEquals(target.pending(), work.preview(id(1), id(11), APPROVAL, cell.point())
                        .ok().toOptional().orElseThrow());
                assertTrue(work.advancePrepared(target.pending(), id(11), APPROVAL, cell.point(),
                        (step, cost) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            }
            assertTrue(work.routingTarget(id(1), id(11), APPROVAL, dimension)
                    .isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
            assertEquals(0, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void arrivalRevalidatesTheExactRouteTargetBeforeAnyDebitOrHold() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var dimension = dimensionFor(id(1));
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimension, req, item -> some(192)).isOk());
            var target = work.routingTarget(id(1), id(11), APPROVAL, dimension).ok().toOptional().orElseThrow();
            var standing = new BlockPoint(ORIGIN.x() - 1, ORIGIN.y(), ORIGIN.z());
            assertEquals(target.pending(), work.arrivedAtWork(target, id(11), APPROVAL, dimension, standing)
                    .ok().toOptional().orElseThrow());
            assertTrue(work.arrivedAtWork(target, id(11), APPROVAL, dimension, new BlockPoint(-100, 64, -100))
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                            ShelterConstructionOrder.Failure.OUT_OF_REACH))));
            assertTrue(work.arrivedAtWork(target, id(12), APPROVAL, dimension, standing)
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                            ShelterConstructionOrder.Failure.WRONG_WORKER))));
            assertTrue(work.arrivedAtWork(target, id(11), new Revision(2), dimension, standing)
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                            ShelterConstructionOrder.Failure.STALE_APPROVAL))));
            assertTrue(work.arrivedAtWork(target, id(11), APPROVAL, dimensionFor(id(2)), standing)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            var changed = new ShelterWorkReservations.RoutingTarget(target.pending(), new Cuboid(ORIGIN, ORIGIN));
            assertTrue(work.arrivedAtWork(changed, id(11), APPROVAL, dimension, standing)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            assertThrows(NullPointerException.class, () -> work.arrivedAtWork(null, id(11), APPROVAL, dimension, standing));
            assertThrows(NullPointerException.class, () -> work.arrivedAtWork(target, id(11), APPROVAL, dimension, null));
            assertEquals(192, work.reserved(ITEM));
            var hold = work.holdPlacement(target.pending(), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            assertTrue(work.arrivedAtWork(target, id(11), APPROVAL, dimension, standing)
                    .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertTrue(work.releasePlacement(hold).isOk());
            assertTrue(work.advancePrepared(target.pending(), id(11), APPROVAL, standing,
                    (step, cost) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            assertTrue(work.arrivedAtWork(target, id(11), APPROVAL, dimension, standing)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            assertEquals(190, work.reserved(ITEM));
            var current = work.routingTarget(id(1), id(11), APPROVAL, dimension).ok().toOptional().orElseThrow();
            assertEquals(current.pending(), work.arrivedAtWork(current, id(11), APPROVAL, dimension,
                    current.pending().step().cell().point()).ok().toOptional().orElseThrow());
            assertTrue(work.cancel(id(1)).isOk());
            assertTrue(work.arrivedAtWork(current, id(11), APPROVAL, dimension, standing)
                    .isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void preparedCommitRejectsStaleCellAndChangedCostWithoutSideEffects() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var standing = req.plan().cellAt(0).point();
            var prepared = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            ShelterWorkReservations.Committer forbidden = (step, cost) -> {
                throw new AssertionError("Rejected preparation must not invoke native code");
            };
            var wrongCost = new ShelterWorkReservations.PendingStep(prepared.step(),
                    some(new PlacementMaterialDemand.Cost(ITEM, 1)));
            assertTrue(work.advancePrepared(wrongCost, id(11), APPROVAL, standing, forbidden)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            assertTrue(work.advancePrepared(prepared, id(12), APPROVAL, standing, forbidden)
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                            ShelterConstructionOrder.Failure.WRONG_WORKER))));
            assertEquals(192, work.reserved(ITEM));
            assertEquals(0, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
            assertTrue(work.advancePrepared(prepared, id(11), APPROVAL, standing,
                    (step, cost) -> ShelterConstructionOrder.Outcome.BLOCKED).isOk());
            assertEquals(192, work.reserved(ITEM));
            assertTrue(work.advancePrepared(prepared, id(11), APPROVAL, standing,
                    (step, cost) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            var nextStanding = req.plan().cellAt(1).point();
            assertTrue(work.advancePrepared(prepared, id(11), APPROVAL, nextStanding, forbidden)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            assertEquals(190, work.reserved(ITEM));
            assertEquals(1, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
            assertTrue(work.cancel(id(1)).isOk());
            assertTrue(work.advancePrepared(prepared, id(11), APPROVAL, standing, forbidden)
                    .isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void exactCostsResolveBeforeAnyReservation() {
        var plan = plan();
        assertTrue(ShelterMaterialRequirements.resolve(plan, state -> none(), new MemoryBudget(64))
                .isErrAnd(error -> error.equals(new PlacementMaterialDemand.Unsupported(
                        new SampleBlockState(BLOCK, java.util.Map.of())))));
        assertTrue(ShelterMaterialRequirements.resolve(plan, state -> some(new PlacementMaterialDemand.Cost(ITEM, 2)),
                new MemoryBudget(0)).isErrAnd(error -> error instanceof PlacementMaterialDemand.MemoryRejected));
        var requirements = requirements();
        int solid = 0;
        for (int i = 0; i < requirements.plan().cellCount(); i++) {
            var cost = requirements.costAt(i);
            if (requirements.plan().cellAt(i).block().isSome()) {
                assertEquals(new PlacementMaterialDemand.Cost(ITEM, 2), cost.toOptional().orElseThrow());
                solid++;
            } else {
                assertTrue(cost.isNone());
            }
        }
        assertEquals(96, solid);
    }

    @Test
    void competingOrdersCannotOverbookAndOnlyConfirmedCellsConsumeClaims() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
            var requirements = requirements();
            try (var work = ShelterWorkReservations.open(budget, backend).ok().toOptional().orElseThrow()) {
                var physical = new int[]{384};
                PlacementMaterialAvailability.Reader stock = item -> some(physical[0]);
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), requirements, stock).isOk());
                assertEquals(192, work.reserved(ITEM));
                assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), requirements, item -> some(383))
                        .isErrAnd(error -> error.equals(new ShelterWorkReservations.Shortage(
                                new PlacementMaterialAvailability.Line(ITEM, 192, 191, 1)))));
                assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), requirements, stock).isOk());
                assertEquals(384, work.reserved(ITEM));
                assertEquals(0, work.reserved(BLOCK));
                assertEquals(ShelterConstructionOrder.Status.BLOCKED, work.advance(id(1), id(11), APPROVAL,
                        ORIGIN, (step, cost) -> ShelterConstructionOrder.Outcome.BLOCKED)
                        .ok().toOptional().orElseThrow().status());
                assertEquals(384, work.reserved(ITEM));
                for (int i = 0; i < requirements.plan().cellCount(); i++) {
                    int index = i;
                    assertEquals(i + 1, work.advance(id(1), id(11), APPROVAL, requirements.plan().cellAt(i).point(),
                            (step, cost) -> {
                                assertEquals(index, step.index());
                                cost.inspect(value -> physical[0] -= value.itemsPerCell());
                                return ShelterConstructionOrder.Outcome.COMMITTED;
                            }).ok().toOptional().orElseThrow().verifiedCells());
                }
                assertEquals(192, physical[0]);
                assertEquals(192, work.reserved(ITEM));
                assertTrue(work.progress(id(1)).isNone());
                assertTrue(work.cancel(id(2)).isOk());
                assertEquals(0, work.reserved(ITEM));
                assertTrue(work.reserve(id(3), HOME, id(11), APPROVAL, dimensionFor(id(3)), requirements, stock).isOk());
                assertEquals(192, work.reserved(ITEM));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void refusesUnknownStockDuplicateWorkerCapacityAndCallbackReentry() {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var req = requirements();
        assertTrue(ShelterWorkReservations.open(new MemoryBudget(0), MemoryBackend.HEAP).isErr());
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            PlacementMaterialAvailability.Reader full = item -> some(Integer.MAX_VALUE);
            assertTrue(work.reserve(id(1), HOME, id(101), APPROVAL, dimensionFor(id(1)), req, item -> none())
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StockRejected(
                            new PlacementMaterialAvailability.Unavailable(ITEM)))));
            assertTrue(work.reserve(id(1), HOME, id(101), APPROVAL, dimensionFor(id(1)), req, item -> some(-1))
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StockRejected(
                            new PlacementMaterialAvailability.InvalidStock(ITEM)))));
            assertTrue(work.reserve(id(1), HOME, id(101), APPROVAL, dimensionFor(id(1)), req, item -> {
                assertTrue(work.reserve(id(2), HOME, id(102), APPROVAL, dimensionFor(id(2)), req, full)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(work.advance(id(2), id(102), APPROVAL, ORIGIN, (s,c) -> {throw new AssertionError();})
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(work.cancel(id(2)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertThrows(IllegalStateException.class, work::close);
                return some(Integer.MAX_VALUE);
            }).isOk());
            assertTrue(work.progress(id(1)).isSome());
            assertTrue(work.reserve(id(1), HOME, id(102), APPROVAL, dimensionFor(id(1)), req, full)
                    .isErrAnd(ShelterWorkReservations.Admission.DUPLICATE_ORDER::equals));
            assertTrue(work.reserve(id(2), HOME, id(101), APPROVAL, dimensionFor(id(2)), req, full)
                    .isErrAnd(ShelterWorkReservations.Admission.WORKER_BUSY::equals));
            assertTrue(work.advance(id(1), id(102), APPROVAL, ORIGIN, (s,c) -> {throw new AssertionError();})
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.StepRejected(
                            ShelterConstructionOrder.Failure.WRONG_WORKER))));
            for (int i = 2; i <= ShelterWorkReservations.CAPACITY; i++) {
                assertTrue(work.reserve(id(i), HOME, id(100+i), APPROVAL, dimensionFor(id(i)), req, full).isOk());
            }
            assertTrue(work.reserve(id(99), HOME, id(199), APPROVAL, dimensionFor(id(99)), req, full)
                    .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
            assertTrue(work.cancel(id(8)).isOk());
            assertTrue(work.reserve(id(99), HOME, id(199), APPROVAL, dimensionFor(id(99)), req, full).isOk());
            assertTrue(work.advance(id(8), id(108), APPROVAL, ORIGIN, (s,c) -> {throw new AssertionError();})
                    .isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
            assertTrue(work.cancel(id(8)).isErrAnd(ShelterWorkReservations.Admission.UNKNOWN_ORDER::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void heldPlacementExcludesCompetingWorkAcrossJournalAcknowledgements() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var busy = ShelterWorkReservations.Admission.BUSY;
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        ShelterWorkReservations.Committer never = (step, cost) -> { throw new AssertionError(); };
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(384)).isOk());
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), req, item -> some(384)).isOk());
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var wrongCost = new ShelterWorkReservations.PendingStep(pending.step(),
                    some(new PlacementMaterialDemand.Cost(ITEM, 1)));
            assertTrue(work.holdPlacement(wrongCost, id(11), APPROVAL, standing).isErrAnd(stale::equals));
            assertTrue(work.holdPlacement(pending, id(12), APPROVAL, standing).isErr());
            var hold = work.holdPlacement(pending, id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            assertTrue(work.holdPlacement(pending, id(11), APPROVAL, standing).isErrAnd(busy::equals));
            assertTrue(work.routingTarget(id(1), id(11), APPROVAL, dimensionFor(id(1))).isErrAnd(busy::equals));
            assertTrue(work.routingTarget(id(2), id(12), APPROVAL, dimensionFor(id(2))).isErrAnd(busy::equals));
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED)
                    .isErrAnd(stale::equals));
            assertTrue(work.journalCheckpoint(hold).isErrAnd(stale::equals));
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing,
                    (s, c) -> { throw new AssertionError(); }).isErrAnd(stale::equals));
            assertTrue(work.reserve(id(3), HOME, id(13), APPROVAL, dimensionFor(id(3)), req, item -> { throw new AssertionError(); })
                    .isErrAnd(busy::equals));
            assertTrue(work.cancel(id(2)).isErrAnd(busy::equals));
            assertTrue(work.preview(id(2), id(12), APPROVAL, standing).isErrAnd(busy::equals));
            assertTrue(work.advance(id(2), id(12), APPROVAL, standing, never).isErrAnd(busy::equals));
            assertTrue(work.advancePrepared(pending, id(11), APPROVAL, standing, never).isErrAnd(busy::equals));
            assertTrue(work.advanceHeld(hold, id(12), APPROVAL, standing, never).isErr());
            assertEquals(384, work.reserved(ITEM));
            assertTrue(work.advanceHeld(hold, id(11), APPROVAL, standing, (step, cost) -> {
                assertTrue(work.releasePlacement(hold).isErrAnd(busy::equals));
                assertTrue(work.advanceHeld(hold, id(11), APPROVAL, standing, never).isErrAnd(busy::equals));
                assertTrue(work.cancel(id(2)).isErrAnd(busy::equals));
                return ShelterConstructionOrder.Outcome.COMMITTED;
            }).isOk());
            assertEquals(382, work.reserved(ITEM));
            assertTrue(work.advanceHeld(hold, id(11), APPROVAL, standing, never).isErrAnd(stale::equals));
            assertTrue(work.cancel(id(2)).isErrAnd(busy::equals));
            assertTrue(work.releasePlacement(hold).isOkAnd(Boolean.TRUE::equals));
            assertTrue(work.releasePlacement(hold).isErrAnd(stale::equals));
            assertTrue(work.advanceHeld(hold, id(11), APPROVAL, standing, never).isErrAnd(stale::equals));
            assertTrue(work.cancel(id(2)).isOk());
            var next = req.plan().cellAt(1).point();
            var second = work.preview(id(1), id(11), APPROVAL, next).ok().toOptional().orElseThrow();
            var replacement = work.holdPlacement(second, id(11), APPROVAL, next).ok().toOptional().orElseThrow();
            assertTrue(work.releasePlacement(hold).isErrAnd(stale::equals));
            assertTrue(work.releasePlacement(replacement).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void uncertainHeldPlacementQuarantinesEntireStockDomain() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var hold = work.holdPlacement(pending, id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            assertTrue(work.advanceHeld(hold, id(11), APPROVAL, standing,
                    (step, cost) -> ShelterConstructionOrder.Outcome.UNCERTAIN).isErr());
            assertTrue(work.releasePlacement(hold).isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertEquals(192, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    private static ShelterPlacementIntent journalIntent(ShelterWorkReservations.PendingStep pending) {
        var step = pending.step();
        var cost = pending.cost().toOptional().orElseThrow();
        return new ShelterPlacementIntent(step.order(), step.settlement(), step.worker(), step.approval(),
                step.index(), dimensionFor(step.order()), step.cell().point(),
                new NamespacedId("minecraft", "air"), step.cell().block().toOptional().orElseThrow(),
                new BlockPoint(0, 64, 0), 0, cost.item(), 32, cost.itemsPerCell());
    }

    @Test
    void journalBoundHoldCannotBypassPersistenceOrRemovalAcknowledgements() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var invalid = new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.INVALID_PHASE);
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        ShelterWorkReservations.NativePlacement never = (s, c) -> { throw new AssertionError(); };
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(pending);
            assertTrue(work.holdJournalPlacement(pending, intent, new NamespacedId("minecraft", "the_nether"),
                    id(11), APPROVAL, standing).isErrAnd(stale::equals));
            var hold = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.advanceHeld(hold, id(11), APPROVAL, standing, (s, c) -> { throw new AssertionError(); }).isErrAnd(stale::equals));
            assertTrue(work.releasePlacement(hold).isErrAnd(stale::equals));
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, never).isErrAnd(invalid::equals));
            assertTrue(work.journalCheckpoint(hold).isErrAnd(invalid::equals));
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED)
                    .isErrAnd(invalid::equals));
            for (var event : List.of(ShelterPlacementProtocol.Event.START_MUTATION,
                    ShelterPlacementProtocol.Event.NATIVE_APPLIED, ShelterPlacementProtocol.Event.NATIVE_NO_EFFECT,
                    ShelterPlacementProtocol.Event.CHECKPOINT_SAVED)) {
                assertTrue(work.acknowledgeJournal(hold, event).isErrAnd(invalid::equals));
            }
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertTrue(work.advanceJournalPlacement(hold, id(12), APPROVAL, standing, never).isErr());
            assertEquals(192, work.reserved(ITEM));
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, (saved, prepared) -> {
                assertEquals(intent, saved);
                assertEquals(pending, prepared);
                assertTrue(work.journalCheckpoint(hold).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, never)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return ShelterWorkReservations.NativeOutcome.APPLIED;
            }).isOk());
            assertEquals(190, work.reserved(ITEM));
            assertEquals(1, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
            var checkpoint = work.journalCheckpoint(hold).ok().toOptional().orElseThrow();
            assertEquals(intent, checkpoint.intent());
            assertEquals(work.progress(id(1)).toOptional().orElseThrow(), checkpoint.progress());
            assertSame(checkpoint, work.journalCheckpoint(hold).ok().toOptional().orElseThrow());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED)
                    .isErrAnd(invalid::equals));
            assertEquals(ShelterPlacementProtocol.Phase.CLEAR_PENDING,
                    work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.CHECKPOINT_SAVED)
                            .ok().toOptional().orElseThrow());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.CHECKPOINT_SAVED)
                    .isErrAnd(invalid::equals));
            assertTrue(work.journalCheckpoint(hold).isErrAnd(invalid::equals));
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, never).isErrAnd(invalid::equals));
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertEquals(ShelterPlacementProtocol.Phase.RELEASED,
                    work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED)
                            .ok().toOptional().orElseThrow());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED).isErrAnd(stale::equals));
            assertTrue(work.journalCheckpoint(hold).isErrAnd(stale::equals));
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, never).isErrAnd(stale::equals));
            assertTrue(work.cancel(id(1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    private static ShelterPlacementSaveCoverage fullCoverage(ShelterWorkReservations.AppliedCheckpoint checkpoint) {
        var intent = checkpoint.intent();
        var chunks = new java.util.HashSet<ShelterPlacementSaveCoverage.Chunk>();
        chunks.add(ShelterPlacementSaveCoverage.chunkAt(intent.dimension(), intent.target()));
        chunks.add(ShelterPlacementSaveCoverage.chunkAt(intent.dimension(), intent.source()));
        return new ShelterPlacementSaveCoverage(checkpoint, chunks, true);
    }

    @Test
    void fileBackedAdmissionRejectsWrongActorAndStoppedSession(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            var plan = new ShelterPlacementJournal.SavedPlan(id(1), HOME, id(11), APPROVAL,
                    dimensionFor(id(1)), req);
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, plan.dimension(), req, item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var pending = directory.resolve("pending.lrpj");
            var receipt = directory.resolve("applied.lrpc");
            var session = new ShelterPlacementSession(work);
            // Real factory construction without relying on OS directory-channel support.
            assertTrue(session.beginFileBacked(step, intent, plan.dimension(), id(12), APPROVAL, standing,
                    pending, receipt, plan, none(), DirectorySync::forceNio).isErr());
            assertTrue(session.beginStop().isOk());
            assertTrue(session.beginFileBacked(step, intent, plan.dimension(), id(11), APPROVAL, standing,
                    pending, receipt, plan, none(), DirectorySync::forceNio).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertTrue(session.stopped());
            assertFalse(java.nio.file.Files.exists(pending));
            assertFalse(java.nio.file.Files.exists(receipt));
            assertTrue(work.cancel(id(1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void fileBackedSessionWaitsForExactOwnerSaveProofBeforeReceipt(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        var plan = new ShelterPlacementJournal.SavedPlan(id(1), HOME, id(11), APPROVAL,
                dimensionFor(id(1)), req);
        var barriers = new java.util.concurrent.ConcurrentLinkedQueue<java.nio.file.Path>();
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        var busy = ShelterWorkReservations.Admission.BUSY;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, plan.dimension(), req, item -> some(192)).isOk());
            var standing = req.plan().cellAt(0).point();
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var expected = new ShelterWorkReservations.AppliedCheckpoint(intent,
                    new ShelterConstructionOrder.Progress(1, req.plan().cellCount(), ShelterConstructionOrder.Status.READY));
            var session = new ShelterPlacementSession(work);
            assertTrue(session.confirmSaved(expected, none(), fullCoverage(expected)).isErrAnd(stale::equals));
            DirectorySync sync = path -> {
                barriers.add(path);
                return DirectorySync.Outcome.FORCED;
            };
            assertTrue(session.beginFileBacked(step, intent, plan.dimension(), id(11), APPROVAL, standing,
                    pendingPath, receiptPath, plan, none(), sync).isOk());
            assertTrue(session.beginFileBacked(step, intent, plan.dimension(), id(11), APPROVAL, standing,
                    pendingPath, receiptPath, plan, none(), sync).isErrAnd(busy::equals));
            assertTrue(session.confirmSaved(expected, none(), fullCoverage(expected)).isErr());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            var phase = session.tick().ok().toOptional().orElseThrow();
            while (phase.isNone() && System.nanoTime() < deadline) {
                Thread.yield();
                phase = session.tick().ok().toOptional().orElseThrow();
            }
            assertEquals(some(ShelterPlacementProtocol.Phase.READY), phase);
            assertTrue(session.advance(id(11), APPROVAL, standing,
                    (i, s) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
            var actual = session.checkpoint().ok().toOptional().orElseThrow();
            assertEquals(expected, actual);
            assertNotSame(expected, actual);
            var applied = some(new ShelterPlacementIntent.Observation(intent.desiredBlock(), intent.item(), intent.afterCount()));
            assertTrue(session.confirmSaved(expected, applied, fullCoverage(expected)).isErrAnd(stale::equals));
            var missingChunks = new ShelterPlacementSaveCoverage(actual, Set.of(), true);
            assertTrue(session.confirmSaved(actual, applied, missingChunks)
                    .isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            var incompleteLogical = new ShelterPlacementSaveCoverage(actual, fullCoverage(actual).chunks(), false);
            assertTrue(session.confirmSaved(actual, applied, incompleteLogical)
                    .isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            assertTrue(session.confirmSaved(actual, applied, fullCoverage(expected))
                    .isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            assertTrue(session.confirmSaved(actual, none(), fullCoverage(actual)).isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            for (var observation : List.of(
                    new ShelterPlacementIntent.Observation(intent.beforeBlock(), intent.item(), intent.beforeCount()),
                    new ShelterPlacementIntent.Observation(intent.desiredBlock(), intent.item(), intent.beforeCount()),
                    new ShelterPlacementIntent.Observation(intent.beforeBlock(), intent.item(), intent.afterCount()),
                    new ShelterPlacementIntent.Observation(intent.desiredBlock(), intent.item(), intent.afterCount() + 1),
                    new ShelterPlacementIntent.Observation(intent.desiredBlock(), new NamespacedId("minecraft", "dirt"), intent.afterCount()))) {
                assertTrue(session.confirmSaved(actual, some(observation), fullCoverage(actual))
                        .isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            }
            for (int i = 0; i < 10; i++) {
                assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            }
            assertFalse(java.nio.file.Files.exists(receiptPath));
            assertEquals(intent, ShelterPlacementJournal.load(pendingPath));
            assertEquals(1, barriers.size());
            var foreign = new java.util.concurrent.FutureTask<>(() ->
                    assertThrows(IllegalStateException.class, () -> session.confirmSaved(actual, applied, fullCoverage(actual))));
            new Thread(foreign).start();
            assertNotNull(foreign.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(session.beginStop().isOk());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertTrue(session.awaitPending().ok().toOptional().orElseThrow().isNone());
            assertTrue(session.confirmSaved(actual, applied, fullCoverage(actual)).isOk()); // fixture-only native save acknowledgement
            assertTrue(session.confirmSaved(actual, applied, fullCoverage(actual)).isErrAnd(stale::equals));
            assertTrue(session.failSaved(actual).isErrAnd(stale::equals));
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.CLEAR_PENDING),
                    session.awaitPending().ok().toOptional().orElseThrow());
            assertEquals(actual, ShelterPlacementJournal.loadCheckpoint(receiptPath));
            assertTrue(session.confirmSaved(actual, applied, fullCoverage(actual)).isErr());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.RELEASED),
                    session.awaitPending().ok().toOptional().orElseThrow());
            assertTrue(session.stopped());
            assertTrue(session.confirmSaved(actual, applied, fullCoverage(actual)).isErrAnd(stale::equals));
            assertFalse(java.nio.file.Files.exists(pendingPath));
            assertEquals(3, barriers.size());
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.cancel(id(1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void definitiveNativeSaveFailureQuarantinesExactCheckpointWithoutReceipt(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        var plan = new ShelterPlacementJournal.SavedPlan(id(1), HOME, id(11), APPROVAL,
                dimensionFor(id(1)), req);
        var barriers = new java.util.concurrent.ConcurrentLinkedQueue<java.nio.file.Path>();
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, plan.dimension(), req, item -> some(192)).isOk());
            var standing = req.plan().cellAt(0).point();
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var expected = new ShelterWorkReservations.AppliedCheckpoint(intent,
                    new ShelterConstructionOrder.Progress(1, req.plan().cellCount(), ShelterConstructionOrder.Status.READY));
            var session = new ShelterPlacementSession(work);
            assertTrue(session.failSaved(expected).isErrAnd(stale::equals));
            assertTrue(session.beginFileBacked(step, intent, plan.dimension(), id(11), APPROVAL, standing,
                    pendingPath, receiptPath, plan, none(), path -> {
                        barriers.add(path);
                        return DirectorySync.Outcome.FORCED;
                    }).isOk());
            assertTrue(session.failSaved(expected).isErr());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            var phase = session.tick().ok().toOptional().orElseThrow();
            while (phase.isNone() && System.nanoTime() < deadline) {
                Thread.yield();
                phase = session.tick().ok().toOptional().orElseThrow();
            }
            assertEquals(some(ShelterPlacementProtocol.Phase.READY), phase);
            assertTrue(session.advance(id(11), APPROVAL, standing,
                    (i, s) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
            var actual = session.checkpoint().ok().toOptional().orElseThrow();
            assertEquals(expected, actual);
            assertTrue(session.failSaved(expected).isErrAnd(stale::equals));
            var foreign = new java.util.concurrent.FutureTask<>(() ->
                    assertThrows(IllegalStateException.class, () -> session.failSaved(actual)));
            new Thread(foreign).start();
            assertNotNull(foreign.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(session.beginStop().isOk());
            assertEquals(ShelterPlacementProtocol.Phase.QUARANTINED,
                    session.failSaved(actual).ok().toOptional().orElseThrow());
            assertTrue(session.failSaved(actual).isErr());
            assertTrue(session.confirmSaved(actual, some(new ShelterPlacementIntent.Observation(
                    intent.desiredBlock(), intent.item(), intent.afterCount())), fullCoverage(actual)).isErr());
            assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED), session.tick().ok().toOptional().orElseThrow());
            assertTrue(session.awaitPending().ok().toOptional().orElseThrow().isNone());
            assertFalse(session.stopped());
            assertFalse(java.nio.file.Files.exists(receiptPath));
            assertEquals(intent, ShelterPlacementJournal.load(pendingPath));
            assertEquals(1, barriers.size());
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void placementSessionOwnsOneTransactionAndStopsWithoutReopening() throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var busy = ShelterWorkReservations.Admission.BUSY;
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        ShelterWorkReservations.NativePlacement never = (i, s) -> { throw new AssertionError(); };
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var session = new ShelterPlacementSession(work);
            ShelterPlacementIo.Writer writer = request -> ShelterPlacementDispatch.Persistence.DURABLE;
            assertFalse(session.stopped());
            assertTrue(session.checkpoint().isErrAnd(stale::equals));
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertTrue(session.awaitPending().isErrAnd(busy::equals));
            assertTrue(session.advance(id(11), APPROVAL, standing, never).isErrAnd(stale::equals));
            assertTrue(session.begin(step, intent, intent.dimension(), id(12), APPROVAL, standing, writer).isErr());
            assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer).isOk());
            assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer).isErrAnd(busy::equals));
            var foreign = new java.util.concurrent.FutureTask<>(() -> {
                assertThrows(IllegalStateException.class, session::tick);
                assertThrows(IllegalStateException.class, session::beginStop);
                return true;
            });
            new Thread(foreign).start();
            assertTrue(foreign.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            var phase = session.tick().ok().toOptional().orElseThrow();
            while (phase.isNone() && System.nanoTime() < deadline) {
                Thread.yield();
                phase = session.tick().ok().toOptional().orElseThrow();
            }
            assertEquals(some(ShelterPlacementProtocol.Phase.READY), phase);
            assertTrue(session.checkpoint().isErr());
            assertTrue(session.advance(id(11), APPROVAL, standing, (i, s) -> {
                assertTrue(session.beginStop().isErrAnd(busy::equals));
                assertTrue(session.tick().isErrAnd(busy::equals));
                assertTrue(session.checkpoint().isErrAnd(busy::equals));
                return ShelterWorkReservations.NativeOutcome.APPLIED;
            }).isOk());
            var checkpoint = session.checkpoint().ok().toOptional().orElseThrow();
            assertTrue(session.confirmSaved(checkpoint, none(), fullCoverage(checkpoint)).isErrAnd(stale::equals));
            assertEquals(intent, checkpoint.intent());
            assertEquals(1, checkpoint.progress().verifiedCells());
            assertEquals(checkpoint, session.checkpoint().ok().toOptional().orElseThrow());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertTrue(session.beginStop().isOk());
            assertFalse(session.stopped());
            assertTrue(session.advance(id(11), APPROVAL, standing, never).isErrAnd(busy::equals));
            assertEquals(some(ShelterPlacementProtocol.Phase.CLEAR_PENDING),
                    session.awaitPending().ok().toOptional().orElseThrow());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.RELEASED), session.awaitPending().ok().toOptional().orElseThrow());
            assertTrue(session.stopped());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertTrue(session.awaitPending().ok().toOptional().orElseThrow().isNone());
            assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer).isErrAnd(busy::equals));
            assertTrue(session.beginStop().isOk());
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.cancel(id(1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void placementSessionRetainsQuarantineAndRejectsNewAdmission() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var session = new ShelterPlacementSession(work);
            ShelterPlacementIo.Writer writer = request -> ShelterPlacementDispatch.Persistence.UNCERTAIN;
            assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer).isOk());
            assertTrue(session.beginStop().isOk());
            assertTrue(session.tick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED),
                    session.awaitPending().ok().toOptional().orElseThrow());
            assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED), session.tick().ok().toOptional().orElseThrow());
            assertFalse(session.stopped());
            assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer)
                    .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void stoppingDrainsIntentAndAppliedCheckpointWithoutAdmittingNativeWrites() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var busy = ShelterWorkReservations.Admission.BUSY;
        ShelterWorkReservations.NativePlacement never = (i, s) -> { throw new AssertionError(); };
        for (boolean applied : List.of(false, true)) {
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                var standing = req.plan().cellAt(0).point();
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
                var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(step);
                var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                        standing).ok().toOptional().orElseThrow();
                var requests = new java.util.concurrent.ConcurrentLinkedQueue<ShelterPlacementDispatch.Request>();
                var io = new ShelterPlacementIo(dispatch, request -> {
                    requests.add(request);
                    return durable;
                });
                if (applied) {
                    assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                    assertEquals(some(ShelterPlacementProtocol.Phase.READY),
                            io.awaitPending().ok().toOptional().orElseThrow());
                    assertTrue(dispatch.advance(id(11), APPROVAL, standing, (i, s) -> {
                        assertTrue(io.stopTick().isErrAnd(busy::equals));
                        return ShelterWorkReservations.NativeOutcome.APPLIED;
                    }).isOk());
                    assertTrue(io.stopTick().ok().toOptional().orElseThrow().isNone());
                    assertTrue(dispatch.advance(id(11), APPROVAL, standing, never).isErrAnd(busy::equals));
                    assertEquals(some(ShelterPlacementProtocol.Phase.CLEAR_PENDING),
                            io.awaitPending().ok().toOptional().orElseThrow());
                } else {
                    assertTrue(io.stopTick().ok().toOptional().orElseThrow().isNone());
                    assertTrue(dispatch.advance(id(11), APPROVAL, standing, never).isErrAnd(busy::equals));
                    assertEquals(some(ShelterPlacementProtocol.Phase.READY),
                            io.awaitPending().ok().toOptional().orElseThrow());
                    assertTrue(dispatch.advance(id(11), APPROVAL, standing, never).isErrAnd(busy::equals));
                    assertEquals(some(ShelterPlacementProtocol.Phase.CLEAR_PENDING),
                            io.stopTick().ok().toOptional().orElseThrow());
                }
                assertTrue(work.cancel(id(1)).isErrAnd(busy::equals));
                assertTrue(io.stopTick().ok().toOptional().orElseThrow().isNone());
                assertEquals(some(ShelterPlacementProtocol.Phase.RELEASED),
                        io.awaitPending().ok().toOptional().orElseThrow());
                assertEquals(new ShelterPlacementDispatch.SaveIntent(intent), requests.remove());
                if (applied) {
                    assertInstanceOf(ShelterPlacementDispatch.SaveCheckpoint.class, requests.remove());
                }
                assertEquals(new ShelterPlacementDispatch.RemoveIntent(intent), requests.remove());
                assertTrue(requests.isEmpty());
                assertEquals(applied ? 190 : 192, work.reserved(ITEM));
                assertTrue(io.stopTick().isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
                assertTrue(dispatch.advance(id(11), APPROVAL, standing, never)
                        .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
                assertTrue(work.cancel(id(1)).isOk());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void stoppingReportsQuarantineAndDoesNotScheduleAnotherWrite() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                    standing).ok().toOptional().orElseThrow();
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            var io = new ShelterPlacementIo(dispatch, request -> {
                calls.incrementAndGet();
                return ShelterPlacementDispatch.Persistence.UNCERTAIN;
            });
            assertTrue(io.stopTick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED),
                    io.awaitPending().ok().toOptional().orElseThrow());
            assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED),
                    io.stopTick().ok().toOptional().orElseThrow());
            assertEquals(1, calls.get());
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertEquals(192, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void diskBackedDispatchPersistsTwoPaidStepsAndAbortsThird(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        var planPath = directory.resolve("approved.lrps");
        var plan = new ShelterPlacementJournal.SavedPlan(id(1), HOME, id(11), APPROVAL,
                dimensionFor(id(1)), req);
        ShelterPlacementJournal.savePlan(planPath, plan);
        var approved = ShelterPlacementJournal.loadPlan(planPath);
        var owner = Thread.currentThread();
        io.github.f000nkkk.livingrealms.foundation.types.Option<ShelterWorkReservations.AppliedCheckpoint> previous = none();
        var confirmations = new java.util.concurrent.atomic.AtomicInteger();
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, plan.dimension(), req, item -> some(192)).isOk());
            for (int i = 0; i < 3; i++) {
                var standing = req.plan().cellAt(i).point();
                var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(step);
                var dispatch = ShelterPlacementDispatch.begin(work, step, intent, plan.dimension(), id(11), APPROVAL,
                        standing).ok().toOptional().orElseThrow();
                var files = new ShelterPlacementFiles(pendingPath, receiptPath, approved, intent, previous, checkpoint -> true, request -> {
                    assertNotSame(owner, Thread.currentThread());
                    confirmations.incrementAndGet(); // fixture barrier, not actual world durability
                });
                var io = new ShelterPlacementIo(dispatch, files);
                assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                assertEquals(some(ShelterPlacementProtocol.Phase.READY), io.awaitPending().ok().toOptional().orElseThrow());
                assertEquals(intent, ShelterPlacementJournal.load(pendingPath));
                if (i < 2) {
                    assertTrue(dispatch.advance(id(11), APPROVAL, standing,
                            (saved, prepared) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
                    assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                    assertEquals(some(ShelterPlacementProtocol.Phase.CLEAR_PENDING),
                            io.awaitPending().ok().toOptional().orElseThrow());
                    var checkpoint = ShelterPlacementJournal.loadCheckpoint(receiptPath);
                    assertEquals(intent, checkpoint.intent());
                    assertEquals(i + 1, checkpoint.progress().verifiedCells());
                    previous = some(checkpoint);
                } else {
                    assertTrue(dispatch.abortBeforeWrite().isOk());
                }
                assertEquals(intent, ShelterPlacementJournal.load(pendingPath));
                assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                assertEquals(some(ShelterPlacementProtocol.Phase.RELEASED),
                        io.awaitPending().ok().toOptional().orElseThrow());
                var evidence = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
                assertTrue(evidence.evidence().pending().isNone());
                assertEquals(previous, evidence.evidence().receipt());
            }
            assertEquals(188, work.reserved(ITEM));
            assertEquals(2, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
            assertEquals(8, confirmations.get());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void placementIoUsesOneDetachedWorkerAndAcknowledgesOnlyOnOwner() throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var owner = Thread.currentThread();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var requests = new java.util.concurrent.ConcurrentLinkedQueue<ShelterPlacementDispatch.Request>();
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                    standing).ok().toOptional().orElseThrow();
            var io = new ShelterPlacementIo(dispatch, request -> {
                assertNotSame(owner, Thread.currentThread());
                requests.add(request);
                if (request instanceof ShelterPlacementDispatch.SaveIntent) {
                    entered.countDown();
                    try {
                        if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                            throw new AssertionError("Owner never released worker fixture");
                        }
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(failure);
                    }
                }
                return durable;
            });
            assertTrue(io.awaitPending().ok().toOptional().orElseThrow().isNone());
            assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
                for (int i = 0; i < 10; i++) {
                    assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                }
                assertEquals(1, requests.size());
                assertTrue(dispatch.advance(id(11), APPROVAL, standing, (i, s) -> { throw new AssertionError(); }).isErr());
            } finally {
                release.countDown();
            }
            assertEquals(some(ShelterPlacementProtocol.Phase.READY), io.awaitPending().ok().toOptional().orElseThrow());
            assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
            assertTrue(dispatch.advance(id(11), APPROVAL, standing,
                    (i, s) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
            assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.CLEAR_PENDING),
                    io.awaitPending().ok().toOptional().orElseThrow());
            assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
            assertEquals(some(ShelterPlacementProtocol.Phase.RELEASED),
                    io.awaitPending().ok().toOptional().orElseThrow());
            assertEquals(3, requests.size());
            assertEquals(new ShelterPlacementDispatch.SaveIntent(intent), requests.remove());
            var checkpoint = assertInstanceOf(ShelterPlacementDispatch.SaveCheckpoint.class, requests.remove());
            assertEquals(intent, checkpoint.checkpoint().intent());
            assertEquals(new ShelterPlacementDispatch.RemoveIntent(intent), requests.remove());
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.cancel(id(1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void placementIoRejectsForeignObservationAndQuarantinesSubmissionRejection() throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        for (boolean reject : List.of(false, true)) {
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                var standing = req.plan().cellAt(0).point();
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
                var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(step);
                var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                        standing).ok().toOptional().orElseThrow();
                var rejection = new java.util.concurrent.RejectedExecutionException("fixture");
                var queued = new java.util.concurrent.atomic.AtomicReference<Runnable>();
                var flight = new io.github.f000nkkk.livingrealms.foundation.async.SingleFlight<ShelterPlacementDispatch.Persistence>(
                        task -> {
                            if (reject) {
                                throw rejection;
                            }
                            queued.set(task);
                        });
                var io = new ShelterPlacementIo(dispatch, request -> ShelterPlacementDispatch.Persistence.DURABLE, flight);
                if (reject) {
                    assertSame(rejection, assertThrows(java.util.concurrent.RejectedExecutionException.class, io::tick));
                    assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                    assertTrue(io.awaitPending().ok().toOptional().orElseThrow().isNone());
                    assertTrue(dispatch.abortBeforeWrite().isErr());
                } else {
                    assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                    var foreign = new java.util.concurrent.FutureTask<>(() -> {
                        assertThrows(IllegalStateException.class, io::awaitPending);
                        assertThrows(IllegalStateException.class, io::tick);
                        return true;
                    });
                    new Thread(foreign).start();
                    assertTrue(foreign.get(5, java.util.concurrent.TimeUnit.SECONDS));
                    assertTrue(flight.isOccupied());
                    assertTrue(Thread.startVirtualThread(queued.get()).join(java.time.Duration.ofSeconds(5)));
                    assertEquals(some(ShelterPlacementProtocol.Phase.READY), io.tick().ok().toOptional().orElseThrow());
                    assertTrue(dispatch.abortBeforeWrite().isOk());
                    assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                    assertTrue(Thread.startVirtualThread(queued.get()).join(java.time.Duration.ofSeconds(5)));
                    assertEquals(some(ShelterPlacementProtocol.Phase.RELEASED),
                            io.tick().ok().toOptional().orElseThrow());
                }
                assertEquals(192, work.reserved(ITEM));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void placementIoQuarantinesFailedPersistenceAndUnexpectedWorkerFault() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        for (boolean exceptional : List.of(false, true)) {
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                var standing = req.plan().cellAt(0).point();
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
                var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(step);
                var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                        standing).ok().toOptional().orElseThrow();
                var failure = new IllegalStateException("worker fixture");
                var io = new ShelterPlacementIo(dispatch, request -> {
                    if (exceptional) {
                        throw failure;
                    }
                    return ShelterPlacementDispatch.Persistence.UNCERTAIN;
                });
                assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                if (exceptional) {
                    assertSame(failure, assertThrows(java.util.concurrent.CompletionException.class,
                            io::awaitPending).getCause());
                } else {
                    assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED),
                            io.awaitPending().ok().toOptional().orElseThrow());
                }
                assertTrue(io.tick().ok().toOptional().orElseThrow().isNone());
                assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertEquals(192, work.reserved(ITEM));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void dispatchCorrelatesEveryPersistenceCompletionAndNeverReissuesAnOutstandingRequest() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            assertTrue(ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(12), APPROVAL,
                    standing).isErr());
            var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                    standing).ok().toOptional().orElseThrow();
            assertTrue(dispatch.abortBeforeWrite().isErr());
            assertTrue(dispatch.advance(id(11), APPROVAL, standing, (i, s) -> { throw new AssertionError(); }).isErr());
            assertTrue(dispatch.complete(new ShelterPlacementDispatch.SaveIntent(intent), durable).isErrAnd(stale::equals));
            var save = dispatch.poll().ok().toOptional().orElseThrow().toOptional().orElseThrow();
            assertEquals(new ShelterPlacementDispatch.SaveIntent(intent), save);
            assertTrue(dispatch.poll().ok().toOptional().orElseThrow().isNone());
            assertTrue(dispatch.complete(new ShelterPlacementDispatch.SaveIntent(intent), durable).isErrAnd(stale::equals));
            assertThrows(NullPointerException.class, () -> dispatch.complete(null, durable));
            assertThrows(NullPointerException.class, () -> dispatch.complete(save, null));
            assertEquals(ShelterPlacementProtocol.Phase.READY,
                    dispatch.complete(save, durable).ok().toOptional().orElseThrow());
            assertTrue(dispatch.complete(save, durable).isErrAnd(stale::equals));
            assertTrue(dispatch.poll().ok().toOptional().orElseThrow().isNone());
            assertTrue(dispatch.advance(id(12), APPROVAL, standing, (i, s) -> { throw new AssertionError(); }).isErr());
            assertTrue(dispatch.advance(id(11), APPROVAL, standing, (i, s) -> {
                assertEquals(intent, i);
                assertEquals(step, s);
                assertTrue(dispatch.poll().isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(dispatch.complete(save, durable).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return ShelterWorkReservations.NativeOutcome.APPLIED;
            }).isOk());
            var checkpoint = assertInstanceOf(ShelterPlacementDispatch.SaveCheckpoint.class,
                    dispatch.poll().ok().toOptional().orElseThrow().toOptional().orElseThrow());
            assertEquals(intent, checkpoint.checkpoint().intent());
            assertEquals(1, checkpoint.checkpoint().progress().verifiedCells());
            assertTrue(dispatch.poll().ok().toOptional().orElseThrow().isNone());
            assertTrue(dispatch.complete(save, durable).isErrAnd(stale::equals));
            assertTrue(dispatch.complete(new ShelterPlacementDispatch.SaveCheckpoint(checkpoint.checkpoint()), durable)
                    .isErrAnd(stale::equals));
            assertEquals(ShelterPlacementProtocol.Phase.CLEAR_PENDING,
                    dispatch.complete(checkpoint, durable).ok().toOptional().orElseThrow());
            var remove = dispatch.poll().ok().toOptional().orElseThrow().toOptional().orElseThrow();
            assertEquals(new ShelterPlacementDispatch.RemoveIntent(intent), remove);
            assertTrue(dispatch.poll().ok().toOptional().orElseThrow().isNone());
            assertTrue(dispatch.complete(checkpoint, durable).isErrAnd(stale::equals));
            assertTrue(dispatch.complete(new ShelterPlacementDispatch.RemoveIntent(intent), durable).isErrAnd(stale::equals));
            assertEquals(ShelterPlacementProtocol.Phase.RELEASED,
                    dispatch.complete(remove, durable).ok().toOptional().orElseThrow());
            assertTrue(dispatch.complete(remove, durable).isErrAnd(stale::equals));
            assertTrue(dispatch.poll().isErrAnd(stale::equals));
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.cancel(id(1)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void dispatchQuarantinesUncertainPersistenceAndSupportsPreWriteAbort() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        for (int failureStage = 0; failureStage < 4; failureStage++) {
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                var standing = req.plan().cellAt(0).point();
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
                var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(step);
                var dispatch = ShelterPlacementDispatch.begin(work, step, intent, intent.dimension(), id(11), APPROVAL,
                        standing).ok().toOptional().orElseThrow();
                var request = dispatch.poll().ok().toOptional().orElseThrow().toOptional().orElseThrow();
                if (failureStage > 0) {
                    assertTrue(dispatch.complete(request, durable).isOk());
                    if (failureStage == 3) {
                        assertTrue(dispatch.abortBeforeWrite().isOk());
                    } else {
                        assertTrue(dispatch.advance(id(11), APPROVAL, standing,
                                (i, s) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
                    }
                    request = dispatch.poll().ok().toOptional().orElseThrow().toOptional().orElseThrow();
                    if (failureStage == 2) {
                        assertTrue(dispatch.complete(request, durable).isOk());
                        request = dispatch.poll().ok().toOptional().orElseThrow().toOptional().orElseThrow();
                    }
                }
                if (failureStage == 3) {
                    assertInstanceOf(ShelterPlacementDispatch.RemoveIntent.class, request);
                    assertEquals(ShelterPlacementProtocol.Phase.RELEASED,
                            dispatch.complete(request, durable).ok().toOptional().orElseThrow());
                    assertEquals(192, work.reserved(ITEM));
                    assertTrue(work.cancel(id(1)).isOk());
                } else {
                    assertEquals(ShelterPlacementProtocol.Phase.QUARANTINED,
                            dispatch.complete(request, uncertain).ok().toOptional().orElseThrow());
                    assertTrue(dispatch.poll().ok().toOptional().orElseThrow().isNone());
                    assertTrue(dispatch.complete(request, durable)
                            .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
                    assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                    assertEquals(failureStage == 0 ? 192 : 190, work.reserved(ITEM));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void journalPhaseDistinguishesPersistenceRefusalAndQuarantineWithoutMutation() {
        var req = requirements();
        var budget = new MemoryBudget(2L * ShelterWorkReservations.MEMORY_BYTES);
        var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow();
                var foreign = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(pending);
            var ordinary = work.holdPlacement(pending, id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            assertTrue(work.journalPhase(ordinary).isErrAnd(stale::equals));
            assertTrue(work.releasePlacement(ordinary).isOk());
            var hold = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(foreign.journalPhase(hold).isErrAnd(stale::equals));
            assertThrows(NullPointerException.class, () -> work.journalPhase(null));
            assertEquals(ShelterPlacementProtocol.Phase.JOURNAL_PENDING,
                    work.journalPhase(hold).ok().toOptional().orElseThrow());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertTrue(work.advanceJournalPlacement(hold, id(12), APPROVAL, standing,
                    (s, c) -> { throw new AssertionError(); }).isErr());
            assertEquals(ShelterPlacementProtocol.Phase.READY,
                    work.journalPhase(hold).ok().toOptional().orElseThrow());
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, (s, c) -> {
                assertTrue(work.journalPhase(hold).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return ShelterWorkReservations.NativeOutcome.APPLIED;
            }).isOk());
            assertEquals(ShelterPlacementProtocol.Phase.CHECKPOINT_PENDING,
                    work.journalPhase(hold).ok().toOptional().orElseThrow());
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.CHECKPOINT_SAVED).isOk());
            assertEquals(ShelterPlacementProtocol.Phase.CLEAR_PENDING,
                    work.journalPhase(hold).ok().toOptional().orElseThrow());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED).isOk());
            assertTrue(work.journalPhase(hold).isErrAnd(stale::equals));

            var nextStanding = req.plan().cellAt(1).point();
            var next = work.preview(id(1), id(11), APPROVAL, nextStanding).ok().toOptional().orElseThrow();
            var nextIntent = journalIntent(next);
            var second = work.holdJournalPlacement(next, nextIntent, nextIntent.dimension(), id(11), APPROVAL,
                    nextStanding).ok().toOptional().orElseThrow();
            assertTrue(work.journalPhase(hold).isErrAnd(stale::equals));
            assertTrue(work.acknowledgeJournal(second, ShelterPlacementProtocol.Event.UNCERTAIN).isOk());
            assertEquals(ShelterPlacementProtocol.Phase.QUARANTINED,
                    work.journalPhase(second).ok().toOptional().orElseThrow());
            assertEquals(190, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void journalBoundNoEffectAndUncertainOutcomesKeepDistinctReleaseRules() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        for (var outcome : List.of(ShelterWorkReservations.NativeOutcome.NO_EFFECT, ShelterWorkReservations.NativeOutcome.UNCERTAIN)) {
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                var standing = req.plan().cellAt(0).point();
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
                var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(pending);
                var hold = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                        .ok().toOptional().orElseThrow();
                assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
                var result = work.advanceJournalPlacement(hold, id(11), APPROVAL, standing, (s, c) -> outcome);
                assertEquals(192, work.reserved(ITEM));
                var removal = work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED);
                if (outcome == ShelterWorkReservations.NativeOutcome.NO_EFFECT) {
                    assertTrue(result.isOk());
                    assertTrue(removal.isOk());
                    assertTrue(work.cancel(id(1)).isOk());
                } else {
                    assertTrue(result.isErr());
                    var quarantined = new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.QUARANTINED);
                    assertTrue(removal.isErrAnd(quarantined::equals));
                    assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing,
                            (s, c) -> { throw new AssertionError(); }).isErrAnd(quarantined::equals));
                    assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void appliedButUnpersistedPlacementKeepsDomainQuarantinedOnCheckpointFailure() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(pending);
            var hold = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing,
                    (s, c) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
            var busy = ShelterWorkReservations.Admission.BUSY;
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), req, item -> { throw new AssertionError(); })
                    .isErrAnd(busy::equals));
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.UNCERTAIN).isOk());
            var quarantined = new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.QUARANTINED);
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.CHECKPOINT_SAVED)
                    .isErrAnd(quarantined::equals));
            assertTrue(work.journalCheckpoint(hold).isErrAnd(quarantined::equals));
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED)
                    .isErrAnd(quarantined::equals));
            assertTrue(work.cancel(id(1)).isErrAnd(busy::equals));
            assertEquals(190, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void journalAbortAndUnexpectedNativeFailureRetainCorrectExclusion() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var invalid = new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.INVALID_PHASE);
        var quarantined = new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.QUARANTINED);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(pending);
            var first = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.acknowledgeJournal(first, ShelterPlacementProtocol.Event.ABORT_BEFORE_WRITE)
                    .isErrAnd(invalid::equals));
            assertTrue(work.acknowledgeJournal(first, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertEquals(ShelterPlacementProtocol.Phase.CLEAR_PENDING,
                    work.acknowledgeJournal(first, ShelterPlacementProtocol.Event.ABORT_BEFORE_WRITE)
                            .ok().toOptional().orElseThrow());
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertTrue(work.acknowledgeJournal(first, ShelterPlacementProtocol.Event.JOURNAL_REMOVED).isOk());
            assertEquals(192, work.reserved(ITEM));
            var second = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.acknowledgeJournal(second, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            var failure = new IllegalStateException("fixture");
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> work.advanceJournalPlacement(second, id(11), APPROVAL, standing,
                            (s, c) -> { throw failure; })));
            assertEquals(ShelterConstructionOrder.Status.UNCERTAIN,
                    work.progress(id(1)).toOptional().orElseThrow().status());
            assertEquals(192, work.reserved(ITEM));
            assertTrue(work.acknowledgeJournal(second, ShelterPlacementProtocol.Event.JOURNAL_REMOVED)
                    .isErrAnd(quarantined::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void finalAppliedCellRetainsCompletedCheckpointAfterClaimRetirement() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterWorkReservations.AppliedCheckpoint checkpoint;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            int last = req.plan().cellCount() - 1;
            for (int i = 0; i < last; i++) {
                assertTrue(work.advance(id(1), id(11), APPROVAL, req.plan().cellAt(i).point(),
                        (s, c) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            }
            assertEquals(2, work.reserved(ITEM));
            var standing = req.plan().cellAt(last).point();
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(pending);
            var hold = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing,
                    (s, c) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
            assertTrue(work.progress(id(1)).isNone());
            assertEquals(0, work.reserved(ITEM));
            checkpoint = work.journalCheckpoint(hold).ok().toOptional().orElseThrow();
            assertEquals(intent, checkpoint.intent());
            assertEquals(new ShelterConstructionOrder.Progress(last + 1, last + 1,
                    ShelterConstructionOrder.Status.COMPLETE), checkpoint.progress());
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> { throw new AssertionError(); })
                    .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.CHECKPOINT_SAVED).isOk());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED).isOk());
        }
        assertEquals(0, budget.reservedBytes());
        assertEquals(ShelterConstructionOrder.Status.COMPLETE, checkpoint.progress().status());
    }

    @Test
    void restoreReclaimsOnlyUnverifiedSuffixAndRejectsMismatchedReceipt() {
        var req = requirements();
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> { throw new AssertionError(); };
        ShelterPlacementJournal.PrefixReader matches = (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterWorkReservations.AppliedCheckpoint checkpoint;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            var standing = req.plan().cellAt(0).point();
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(pending);
            var hold = work.holdJournalPlacement(pending, intent, intent.dimension(), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertTrue(work.advanceJournalPlacement(hold, id(11), APPROVAL, standing,
                    (s, c) -> ShelterWorkReservations.NativeOutcome.APPLIED).isOk());
            checkpoint = work.journalCheckpoint(hold).ok().toOptional().orElseThrow();
            var saved = new ShelterPlacementJournal.SavedPlan(intent.order(), intent.settlement(), intent.worker(),
                    intent.approval(), intent.dimension(), req);
            assertTrue(work.restore(checkpoint, saved, neverRead, item -> { throw new AssertionError(); })
                    .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
        }
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var intent = checkpoint.intent();
            var saved = new ShelterPlacementJournal.SavedPlan(intent.order(), intent.settlement(), intent.worker(),
                    intent.approval(), intent.dimension(), req);
            var stale = ShelterWorkReservations.Admission.STALE_PREVIEW;
            var noStock = (PlacementMaterialAvailability.Reader) item -> { throw new AssertionError(); };
            for (var progress : List.of(
                    new ShelterConstructionOrder.Progress(1, req.plan().cellCount(), ShelterConstructionOrder.Status.COMPLETE),
                    new ShelterConstructionOrder.Progress(1, req.plan().cellCount() + 1, ShelterConstructionOrder.Status.READY),
                    new ShelterConstructionOrder.Progress(2, req.plan().cellCount(), ShelterConstructionOrder.Status.READY))) {
                assertTrue(work.restore(new ShelterWorkReservations.AppliedCheckpoint(intent, progress),
                        saved, neverRead, noStock).isErrAnd(stale::equals));
            }
            for (var different : List.of(
                    new ShelterPlacementJournal.SavedPlan(id(99), intent.settlement(), intent.worker(),
                            intent.approval(), intent.dimension(), req),
                    new ShelterPlacementJournal.SavedPlan(intent.order(), id(99), intent.worker(),
                            intent.approval(), intent.dimension(), req),
                    new ShelterPlacementJournal.SavedPlan(intent.order(), intent.settlement(), id(99),
                            intent.approval(), intent.dimension(), req),
                    new ShelterPlacementJournal.SavedPlan(intent.order(), intent.settlement(), intent.worker(),
                            new Revision(intent.approval().value() + 1), intent.dimension(), req),
                    new ShelterPlacementJournal.SavedPlan(intent.order(), intent.settlement(), intent.worker(),
                            intent.approval(), new NamespacedId("minecraft", "the_nether"), req))) {
                assertTrue(work.restore(checkpoint, different, neverRead, noStock).isErrAnd(stale::equals));
            }
            int last = req.plan().cellCount() - 1;
            var finalIntent = journalIntent(new ShelterWorkReservations.PendingStep(
                    new ShelterConstructionOrder.Step(intent.order(), intent.settlement(), intent.worker(),
                            intent.approval(), last, req.plan().cellAt(last)), req.costAt(last)));
            assertTrue(work.restore(new ShelterWorkReservations.AppliedCheckpoint(finalIntent,
                    new ShelterConstructionOrder.Progress(last + 1, last + 1, ShelterConstructionOrder.Status.READY)),
                    saved, neverRead, noStock).isErrAnd(stale::equals));
            assertTrue(work.restore(checkpoint, saved, matches, item -> some(189))
                    .isErrAnd(error -> error.equals(new ShelterWorkReservations.Shortage(
                            new PlacementMaterialAvailability.Line(ITEM, 190, 189, 1)))));
            assertEquals(0, work.reserved(ITEM));
            for (var observation : List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                    ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
                assertTrue(work.restore(checkpoint, saved, (dimension, cell) -> observation, noStock)
                        .isErrAnd(error -> error.equals(new ShelterWorkReservations.PrefixRejected(
                                new ShelterPlacementJournal.PrefixCheck(0, observation)))));
                assertEquals(0, work.reserved(ITEM));
                assertTrue(work.progress(id(1)).isNone());
            }
            assertThrows(IllegalStateException.class, () -> work.restore(checkpoint, saved, (dimension, cell) -> {
                throw new IllegalStateException("prefix read failed");
            }, noStock));
            assertEquals(0, work.reserved(ITEM));
            assertEquals(checkpoint.progress(), work.restore(checkpoint, saved, (dimension, cell) -> {
                assertEquals(intent.dimension(), dimension);
                assertEquals(req.plan().cellAt(0), cell);
                assertTrue(work.restore(checkpoint, saved, neverRead, noStock)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), req, noStock)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return ShelterPlacementJournal.PrefixObservation.MATCH;
            }, item -> {
                assertTrue(work.restore(checkpoint, saved, neverRead, noStock)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                return some(190);
            }).ok().toOptional().orElseThrow());
            assertEquals(190, work.reserved(ITEM));
            var standing = req.plan().cellAt(1).point();
            assertEquals(1, work.preview(id(1), id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow().step().index());
            assertTrue(work.advance(id(1), id(11), APPROVAL, standing,
                    (s, c) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            assertEquals(188, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    private static ShelterPlacementJournal.ApprovedRecovery recovery(int order, int worker,
            ShelterMaterialRequirements req) {
        var pending = new ShelterWorkReservations.PendingStep(new ShelterConstructionOrder.Step(
                id(order), HOME, id(worker), APPROVAL, 0, req.plan().cellAt(0)), req.costAt(0));
        return recovery(pending, req, new NamespacedId("minecraft", "overworld"));
    }

    private static ShelterPlacementJournal.ApprovedRecovery recovery(ShelterWorkReservations.PendingStep pending,
            ShelterMaterialRequirements req, NamespacedId dimension) {
        var base = journalIntent(pending);
        var intent = new ShelterPlacementIntent(base.order(), base.settlement(), base.worker(), base.approval(),
                base.cellIndex(), dimension, base.target(), base.beforeBlock(), base.desiredBlock(),
                base.source(), base.slot(), base.item(), base.beforeCount(), base.cost());
        var plan = new ShelterPlacementJournal.SavedPlan(intent.order(), HOME, intent.worker(),
                APPROVAL, intent.dimension(), req);
        var receipt = new ShelterWorkReservations.AppliedCheckpoint(intent,
                new ShelterConstructionOrder.Progress(1, req.plan().cellCount(), ShelterConstructionOrder.Status.READY));
        return new ShelterPlacementJournal.ApprovedRecovery(plan,
                new ShelterPlacementJournal.RecoveryEvidence(none(), some(receipt)));
    }

    @Test
    void liveAdmissionRejectsOverlapsAndWrongDimensionIntent() {
        var req = requirements();
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var dimension = dimensionFor(id(1));
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        PlacementMaterialAvailability.Reader neverStock = item -> { throw new AssertionError(); };
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimension, req, item -> some(576)).isOk());
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimension, req, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimension, adjacent, item -> some(576)).isOk());
            assertTrue(work.reserve(id(3), HOME, id(13), APPROVAL, dimensionFor(id(3)), req, item -> some(576)).isOk());
            assertEquals(576, work.reserved(ITEM));

            var standing = req.plan().cellAt(0).point();
            var pending = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var exact = journalIntent(pending);
            var wrong = new ShelterPlacementIntent(exact.order(), exact.settlement(), exact.worker(), exact.approval(),
                    exact.cellIndex(), dimensionFor(id(3)), exact.target(), exact.beforeBlock(), exact.desiredBlock(),
                    exact.source(), exact.slot(), exact.item(), exact.beforeCount(), exact.cost());
            assertTrue(work.holdJournalPlacement(pending, wrong, wrong.dimension(), id(11), APPROVAL, standing)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            assertTrue(work.preview(id(1), id(11), APPROVAL, standing).isOk());
            assertEquals(576, work.reserved(ITEM));
            var hold = work.holdJournalPlacement(pending, exact, dimension, id(11), APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED).isOk());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.ABORT_BEFORE_WRITE).isOk());
            assertTrue(work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_REMOVED).isOk());
            assertTrue(work.cancel(id(1)).isOk());
            assertTrue(work.reserve(id(4), HOME, id(14), APPROVAL, dimension, req, item -> some(576)).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void individualRecoveryRejectsLiveConflictsBeforeReadingPrefixOrStock() {
        var req = requirements();
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var dimension = dimensionFor(id(1));
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader neverRead = (world, cell) -> { throw new AssertionError(); };
        PlacementMaterialAvailability.Reader neverStock = item -> { throw new AssertionError(); };
        PlacementMaterialAvailability.Reader full = item -> some(Integer.MAX_VALUE);
        ShelterPlacementJournal.PrefixReader matches =
                (world, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimension, req, full).isOk());
            assertTrue(work.resumeCleared(recovery(1, 12, adjacent), neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.DUPLICATE_ORDER::equals));
            assertTrue(work.resumeCleared(recovery(2, 11, adjacent), neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.WORKER_BUSY::equals));
            assertTrue(work.resumeCleared(recovery(2, 12, req), neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertEquals(192, work.reserved(ITEM));
            assertTrue(work.resumeCleared(recovery(2, 12, adjacent), matches, full).isOk());
            assertEquals(382, work.reserved(ITEM));
            for (int i = 3; i <= ShelterWorkReservations.CAPACITY; i++) {
                assertTrue(work.reserve(id(i), HOME, id(10 + i), APPROVAL, dimensionFor(id(i)), req, full).isOk());
            }
            var other = recovery(new ShelterWorkReservations.PendingStep(new ShelterConstructionOrder.Step(
                    id(99), HOME, id(199), APPROVAL, 0, req.plan().cellAt(0)), req.costAt(0)), req,
                    new NamespacedId("minecraft", "the_nether"));
            assertTrue(work.resumeCleared(other, neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
            assertEquals(382 + (ShelterWorkReservations.CAPACITY - 2) * 192, work.reserved(ITEM));
            assertTrue(work.cancel(id(3)).isOk());
            assertTrue(work.resumeCleared(other, matches, full).isOk());
            assertEquals(380 + (ShelterWorkReservations.CAPACITY - 2) * 192, work.reserved(ITEM));
            assertEquals(1, work.progress(id(99)).toOptional().orElseThrow().verifiedCells());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void startupDomainPreflightsEveryJournalBeforeAnyWorldOrStockRead() {
        var first = recovery(1, 11, requirements());
        var second = recovery(2, 12, requirements(planAt(new BlockPoint(8, 64, 5))));
        var receipt = second.evidence().receipt().toOptional().orElseThrow();
        var missing = new ShelterPlacementJournal.ApprovedRecovery(second.plan(),
                new ShelterPlacementJournal.RecoveryEvidence(none(), none()));
        var unresolved = new ShelterPlacementJournal.ApprovedRecovery(second.plan(),
                new ShelterPlacementJournal.RecoveryEvidence(some(receipt.intent()), some(receipt)));
        var forged = new ShelterPlacementJournal.ApprovedRecovery(second.plan(),
                new ShelterPlacementJournal.RecoveryEvidence(none(), first.evidence().receipt()));
        var terminal = new ShelterPlacementJournal.ApprovedRecovery(second.plan(),
                new ShelterPlacementJournal.RecoveryEvidence(none(), some(
                        new ShelterWorkReservations.AppliedCheckpoint(receipt.intent(),
                                new ShelterConstructionOrder.Progress(receipt.progress().totalCells(),
                                        receipt.progress().totalCells(), ShelterConstructionOrder.Status.COMPLETE)))));
        var cases = List.of(missing, unresolved, forged, terminal);
        var failures = List.of(ShelterWorkReservations.Admission.MISSING_CHECKPOINT,
                ShelterWorkReservations.Admission.UNRESOLVED_JOURNAL,
                ShelterWorkReservations.Admission.STALE_PREVIEW, ShelterWorkReservations.Admission.STALE_PREVIEW);
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected world read");
        PlacementMaterialAvailability.Reader neverStock = item -> fail("unexpected stock read");
        // Even a budget too small for one domain must not mask record rejection.
        for (var budget : List.of(new MemoryBudget(1), new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES))) {
            for (int i = 0; i < cases.size(); i++) {
                var expected = new ShelterWorkReservations.RecoveryRejected(id(2), failures.get(i));
                assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                        List.of(first, cases.get(i)), neverRead, neverStock).isErrAnd(expected::equals));
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void startupDomainVerifiesAllPrefixesBeforeAnyStockReadWithoutRepeatingThem() {
        var first = recovery(1, 11, requirements());
        var second = recovery(2, 12, requirements(planAt(new BlockPoint(8, 64, 5))));
        var orders = List.of(first, second);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var firstCell = first.plan().requirements().plan().cellAt(0);
        var secondCell = second.plan().requirements().plan().cellAt(0);
        for (var failure : List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
            var seen = new java.util.ArrayList<MaterializedShelter.Cell>();
            var rejected = new ShelterWorkReservations.RecoveryRejected(id(2),
                    new ShelterWorkReservations.PrefixRejected(new ShelterPlacementJournal.PrefixCheck(0, failure)));
            assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, orders,
                    (dimension, cell) -> {
                        seen.add(cell);
                        return cell.equals(secondCell) ? failure : ShelterPlacementJournal.PrefixObservation.MATCH;
                    }, item -> fail("stock queried before all prefixes passed")).isErrAnd(rejected::equals));
            assertEquals(List.of(firstCell, secondCell), seen);
            assertEquals(0, budget.reservedBytes());
        }
        var seen = new java.util.ArrayList<MaterializedShelter.Cell>();
        var queries = new java.util.concurrent.atomic.AtomicInteger();
        try (var work = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, orders,
                (dimension, cell) -> {
                    assertEquals(0, queries.get());
                    seen.add(cell);
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, item -> {
                    assertEquals(List.of(firstCell, secondCell), seen);
                    queries.incrementAndGet();
                    return some(380);
                }).ok().toOptional().orElseThrow()) {
            assertEquals(380, work.reserved(ITEM));
            assertEquals(1, queries.get());
            assertEquals(List.of(firstCell, secondCell), seen);
        }
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> ShelterWorkReservations.recoverDomain(
                budget, MemoryBackend.HEAP, orders, (dimension, cell) -> {
                    if (cell.equals(secondCell)) throw new IllegalStateException("prefix read failed");
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, item -> fail("unexpected stock query")));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void startupDomainUsesOneQuantityPerItemAndNeverOvercommitsSharedStock() {
        var first = recovery(1, 11, requirements());
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var second = recovery(2, 12, adjacent);
        var orders = List.of(first, second);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader matches =
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        var count = new java.util.concurrent.atomic.AtomicInteger();
        var shortage = new ShelterWorkReservations.RecoveryRejected(id(2), new ShelterWorkReservations.Shortage(
                new PlacementMaterialAvailability.Line(ITEM, 190, 189, 1)));
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, orders, matches,
                item -> some(count.incrementAndGet() == 1 ? 379 : Integer.MAX_VALUE)).isErrAnd(shortage::equals));
        assertEquals(1, count.get());
        assertEquals(0, budget.reservedBytes());

        var otherItem = new NamespacedId("minecraft", "stone");
        var other = ShelterMaterialRequirements.resolve(adjacent.plan(), state ->
                some(new PlacementMaterialDemand.Cost(otherItem, 2)), new MemoryBudget(64))
                .ok().toOptional().orElseThrow();
        var distinct = List.of(first, recovery(2, 12, other));
        var seen = new java.util.ArrayList<NamespacedId>();
        try (var work = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, distinct, matches,
                item -> {
                    seen.add(item);
                    return some(190);
                }).ok().toOptional().orElseThrow()) {
            assertEquals(190, work.reserved(ITEM));
            assertEquals(190, work.reserved(otherItem));
            assertEquals(List.of(ITEM, otherItem), seen);
        }
        assertEquals(0, budget.reservedBytes());
        for (var unknown : List.of(
                new PlacementMaterialAvailability.Unavailable(otherItem),
                new PlacementMaterialAvailability.InvalidStock(otherItem))) {
            var rejected = new ShelterWorkReservations.RecoveryRejected(id(2),
                    new ShelterWorkReservations.StockRejected(unknown));
            assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, distinct, matches,
                    item -> item.equals(ITEM) ? some(190)
                            : unknown instanceof PlacementMaterialAvailability.Unavailable ? none() : some(-1))
                    .isErrAnd(rejected::equals));
            assertEquals(0, budget.reservedBytes());
        }
    }

    private static ShelterPlacementJournal.ApprovedRecovery completedRecovery(int order, int worker,
            ShelterMaterialRequirements requirements) {
        var first = recovery(order, worker, requirements);
        int total = requirements.plan().cellCount();
        var step = new ShelterWorkReservations.PendingStep(new ShelterConstructionOrder.Step(
                id(order), HOME, id(worker), APPROVAL, total - 1, requirements.plan().cellAt(total - 1)),
                requirements.costAt(total - 1));
        var base = journalIntent(step);
        var intent = new ShelterPlacementIntent(base.order(), base.settlement(), base.worker(), base.approval(),
                base.cellIndex(), first.plan().dimension(), base.target(), base.beforeBlock(), base.desiredBlock(),
                base.source(), base.slot(), base.item(), base.beforeCount(), base.cost());
        return new ShelterPlacementJournal.ApprovedRecovery(first.plan(),
                new ShelterPlacementJournal.RecoveryEvidence(none(), some(
                        new ShelterWorkReservations.AppliedCheckpoint(intent, new ShelterConstructionOrder.Progress(
                                total, total, ShelterConstructionOrder.Status.COMPLETE)))));
    }

    @Test
    void mixedStartupChecksCompletedGeometryAndEveryCellWithoutRecreatingClaims() {
        var active = recovery(1, 11, requirements());
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var finished = completedRecovery(2, 11, adjacent);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected world read");
        PlacementMaterialAvailability.Reader neverStock = item -> fail("unexpected stock read");
        var overlap = completedRecovery(2, 11, requirements());
        var duplicate = completedRecovery(1, 11, adjacent);
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, List.of(active),
                List.of(overlap), neverRead, neverStock).isErrAnd(new ShelterWorkReservations.RecoveryRejected(
                        id(2), ShelterWorkReservations.Admission.OVERLAPPING_PLAN)::equals));
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, List.of(active),
                List.of(duplicate), neverRead, neverStock).isErrAnd(new ShelterWorkReservations.RecoveryRejected(
                        id(1), ShelterWorkReservations.Admission.DUPLICATE_ORDER)::equals));
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, List.of(active),
                List.of(recovery(2, 11, adjacent)), neverRead, neverStock)
                .isErrAnd(new ShelterWorkReservations.RecoveryRejected(
                        id(2), ShelterWorkReservations.Admission.STALE_PREVIEW)::equals));
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, List.of(),
                java.util.Collections.nCopies(ShelterWorkReservations.CAPACITY + 1, finished), neverRead, neverStock)
                .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
        assertEquals(0, budget.reservedBytes());

        int total = adjacent.plan().cellCount();
        var finalCell = adjacent.plan().cellAt(total - 1);
        for (var failure : List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
            var rejected = new ShelterWorkReservations.RecoveryRejected(id(2),
                    new ShelterWorkReservations.PrefixRejected(new ShelterPlacementJournal.PrefixCheck(total - 1, failure)));
            assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP, List.of(active),
                    List.of(finished), (dimension, cell) -> cell.equals(finalCell)
                            ? failure : ShelterPlacementJournal.PrefixObservation.MATCH, neverStock).isErrAnd(rejected::equals));
            assertEquals(0, budget.reservedBytes());
        }
        // Identical coordinates in distinct dimensions are not an overlap.
        var req = active.plan().requirements();
        var otherDimension = recovery(new ShelterWorkReservations.PendingStep(new ShelterConstructionOrder.Step(
                id(1), HOME, id(11), APPROVAL, 0, req.plan().cellAt(0)), req.costAt(0)), req,
                new NamespacedId("minecraft", "the_nether"));
        try (var separate = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(otherDimension), List.of(overlap),
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH,
                item -> some(190)).ok().toOptional().orElseThrow()) {
            assertEquals(190, separate.reserved(ITEM));
            assertTrue(separate.progress(id(2)).isNone());
        }
        assertEquals(0, budget.reservedBytes());
        var visited = new java.util.concurrent.atomic.AtomicInteger();
        try (var work = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(active), List.of(finished), (dimension, cell) -> {
                    visited.incrementAndGet();
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, item -> {
                    assertEquals(total + 1, visited.get());
                    return some(190);
                }).ok().toOptional().orElseThrow()) {
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.progress(id(1)).isSome());
            assertTrue(work.progress(id(2)).isNone());
        }
        assertEquals(0, budget.reservedBytes());
        try (var work = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(), List.of(finished), (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH,
                neverStock).ok().toOptional().orElseThrow()) {
            assertEquals(0, work.reserved(ITEM));
            assertTrue(work.progress(id(2)).isNone());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void restoredCompletedFootprintsProtectLaterAdmissionsWithoutOccupyingWorkers() {
        var req = requirements();
        var finished = completedRecovery(1, 11, req);
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader matches =
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected world read");
        PlacementMaterialAvailability.Reader neverStock = item -> fail("unexpected stock read");
        var world = finished.plan().dimension();
        var nether = new NamespacedId("minecraft", "the_nether");
        try (var work = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(), List.of(finished), matches, neverStock).ok().toOptional().orElseThrow()) {
            assertEquals(0, work.reserved(ITEM));
            assertEquals(List.of(new ShelterWorkReservations.CompletedFootprint(id(1), world,
                    req.plan().geometry().bounds())), work.completedSnapshot());
            assertTrue(work.progress(id(1)).isNone());
            assertTrue(work.reserve(id(1), HOME, id(12), APPROVAL, nether, adjacent, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.DUPLICATE_ORDER::equals));
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, world, req, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertTrue(work.resumeCleared(recovery(2, 12, req), neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertTrue(work.reserve(id(2), HOME, id(11), APPROVAL, world, adjacent, item -> some(384)).isOk());
            assertTrue(work.reserve(id(3), HOME, id(13), APPROVAL, nether, req, item -> some(384)).isOk());
            assertEquals(384, work.reserved(ITEM));
            assertTrue(work.cancel(id(2)).isOk());
            assertTrue(work.reserve(id(4), HOME, id(11), APPROVAL, world, req, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertEquals(192, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void newlyCompletedFootprintsAreRegisteredOnlyAfterClearedVerifiedEvidence() {
        var req = requirements();
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var finished = completedRecovery(1, 11, req);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader matches =
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected world read");
        PlacementMaterialAvailability.Reader neverStock = item -> fail("unexpected stock read");
        var world = finished.plan().dimension();
        var nether = new NamespacedId("minecraft", "the_nether");
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.registerCompleted(recovery(1, 11, req), neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
            var receipt = finished.evidence().receipt().toOptional().orElseThrow();
            var unresolved = new ShelterPlacementJournal.ApprovedRecovery(finished.plan(),
                    new ShelterPlacementJournal.RecoveryEvidence(some(receipt.intent()), some(receipt)));
            assertTrue(work.registerCompleted(unresolved, neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.UNRESOLVED_JOURNAL::equals));
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, world, req, item -> some(192)).isOk());
            assertTrue(work.registerCompleted(finished, neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.DUPLICATE_ORDER::equals));
            assertTrue(work.registerCompleted(completedRecovery(2, 12, req), neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertTrue(work.cancel(id(1)).isOk());
            for (var failure : List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                    ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
                assertTrue(work.registerCompleted(finished, (dimension, cell) -> failure)
                        .isErrAnd(new ShelterWorkReservations.PrefixRejected(
                                new ShelterPlacementJournal.PrefixCheck(0, failure))::equals));
            }
            assertThrows(IllegalStateException.class, () -> work.registerCompleted(finished,
                    (dimension, cell) -> { throw new IllegalStateException("read failed"); }));
            assertTrue(work.reserve(id(3), HOME, id(13), APPROVAL, nether, req, item -> some(192)).isOk());
            var before = work.completedSnapshot();
            assertTrue(before.isEmpty());
            var visited = new java.util.concurrent.atomic.AtomicInteger();
            assertTrue(work.registerCompleted(finished, (dimension, cell) -> {
                visited.incrementAndGet();
                assertTrue(work.registerCompleted(finished, neverRead)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(work.reserve(id(4), HOME, id(14), APPROVAL, world, adjacent, neverStock)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertThrows(IllegalStateException.class, work::close);
                return ShelterPlacementJournal.PrefixObservation.MATCH;
            }).isOk());
            assertEquals(req.plan().cellCount(), visited.get());
            assertTrue(before.isEmpty());
            assertEquals(List.of(new ShelterWorkReservations.CompletedFootprint(id(1), world,
                    req.plan().geometry().bounds())), work.completedSnapshot());
            assertThrows(UnsupportedOperationException.class, () -> work.completedSnapshot().clear());
            assertEquals(192, work.reserved(ITEM));
            assertTrue(work.registerCompleted(finished, neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.DUPLICATE_ORDER::equals));
            assertTrue(work.registerCompleted(completedRecovery(2, 12, req), neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
            assertTrue(work.reserve(id(4), HOME, id(11), APPROVAL, world, adjacent, item -> some(384)).isOk());
            assertTrue(work.cancel(id(4)).isOk());
            for (int i = 1; i < ShelterWorkReservations.CAPACITY; i++) {
                var next = requirements(planAt(new BlockPoint(3 + 5 * i, 64, 5)));
                assertTrue(work.registerCompleted(completedRecovery(100 + i, 11, next), matches).isOk());
            }
            var extra = requirements(planAt(new BlockPoint(3 + 5 * ShelterWorkReservations.CAPACITY, 64, 5)));
            assertTrue(work.registerCompleted(completedRecovery(999, 11, extra), neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
            assertTrue(work.reserve(id(4), HOME, id(11), APPROVAL, world, adjacent, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void completedRegistrationRespectsHeldPlacementAndIndependentGeometry() {
        var req = requirements();
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var finished = completedRecovery(1, 11, req);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var world = finished.plan().dimension();
        var nether = new NamespacedId("minecraft", "the_nether");
        ShelterPlacementJournal.PrefixReader matches =
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected world read");
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, world, adjacent, item -> some(192)).isOk());
            var standing = adjacent.plan().cellAt(0).point();
            var step = work.preview(id(2), id(12), APPROVAL, standing).ok().toOptional().orElseThrow();
            var hold = work.holdPlacement(step, id(12), APPROVAL, standing).ok().toOptional().orElseThrow();
            assertTrue(work.registerCompleted(finished, neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertTrue(work.releasePlacement(hold).isOk());
            assertTrue(work.registerCompleted(finished, matches).isOk());
            var second = completedRecovery(3, 11, req);
            var prior = second.plan();
            var receipt = second.evidence().receipt().toOptional().orElseThrow();
            var original = receipt.intent();
            var foreign = new ShelterPlacementIntent(original.order(), original.settlement(), original.worker(),
                    original.approval(), original.cellIndex(), nether, original.target(), original.beforeBlock(),
                    original.desiredBlock(), original.source(), original.slot(), original.item(),
                    original.beforeCount(), original.cost());
            var foreignPlan = new ShelterPlacementJournal.SavedPlan(prior.order(), prior.settlement(), prior.worker(),
                    prior.approval(), nether, prior.requirements());
            var foreignRecovery = new ShelterPlacementJournal.ApprovedRecovery(foreignPlan,
                    new ShelterPlacementJournal.RecoveryEvidence(none(), some(
                            new ShelterWorkReservations.AppliedCheckpoint(foreign, receipt.progress()))));
            assertTrue(work.registerCompleted(foreignRecovery, matches).isOk());
            assertEquals(2, work.completedSnapshot().size());
            assertEquals(192, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void catalogStartupUsesSameTerminalSnapshotAndRejectsBadIndexBeforeHostReads(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws java.io.IOException {
        var req = requirements();
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var active = recovery(1, 11, req);
        var finished = completedRecovery(2, 11, adjacent);
        var entry = new ShelterWorkReservations.CompletedFootprint(finished.plan().order(),
                finished.plan().dimension(), adjacent.plan().geometry().bounds());
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var catalog = directory.resolve("completed.lrbc");
        var wrong = directory.resolve("wrong.lrbc");
        var empty = directory.resolve("empty.lrbc");
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected world read");
        PlacementMaterialAvailability.Reader neverStock = item -> fail("unexpected stock read");
        assertThrows(java.io.IOException.class, () -> ShelterPlacementJournal.recoverCatalogDomain(
                catalog, budget, MemoryBackend.HEAP, List.of(active), List.of(finished), neverRead, neverStock));
        ShelterPlacementJournal.saveCompletedCatalog(catalog, List.of(entry));
        ShelterPlacementJournal.saveCompletedCatalog(wrong, List.of(new ShelterWorkReservations.CompletedFootprint(
                id(99), entry.dimension(), entry.bounds())));
        ShelterPlacementJournal.saveCompletedCatalog(empty, List.of());
        for (var path : List.of(wrong, empty)) {
            assertThrows(java.io.IOException.class, () -> ShelterPlacementJournal.recoverCatalogDomain(
                    path, budget, MemoryBackend.HEAP, List.of(active), List.of(finished), neverRead, neverStock));
            assertEquals(0, budget.reservedBytes());
        }
        assertTrue(ShelterPlacementJournal.recoverCatalogDomain(catalog, budget, MemoryBackend.HEAP,
                java.util.Collections.nCopies(ShelterWorkReservations.CAPACITY + 1, active),
                List.of(finished), neverRead, neverStock).isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
        assertTrue(ShelterPlacementJournal.recoverCatalogDomain(catalog, budget, MemoryBackend.HEAP,
                List.of(active), java.util.Collections.nCopies(ShelterWorkReservations.CAPACITY + 1, finished),
                neverRead, neverStock).isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
        var intact = java.nio.file.Files.readAllBytes(catalog);
        var corrupt = intact.clone();
        corrupt[0] ^= 1;
        java.nio.file.Files.write(catalog, corrupt);
        assertThrows(java.io.IOException.class, () -> ShelterPlacementJournal.recoverCatalogDomain(
                catalog, budget, MemoryBackend.HEAP, List.of(active), List.of(finished), neverRead, neverStock));
        assertEquals(0, budget.reservedBytes());
        java.nio.file.Files.write(catalog, intact);
        assertTrue(ShelterPlacementJournal.recoverCatalogDomain(catalog, new MemoryBudget(1), MemoryBackend.HEAP,
                List.of(active), List.of(finished), neverRead, neverStock)
                .isErrAnd(ShelterWorkReservations.MemoryRejected.class::isInstance));
        var last = adjacent.plan().cellAt(adjacent.plan().cellCount() - 1);
        assertTrue(ShelterPlacementJournal.recoverCatalogDomain(catalog, budget, MemoryBackend.HEAP,
                List.of(active), List.of(finished), (dimension, cell) -> cell.equals(last)
                        ? ShelterPlacementJournal.PrefixObservation.UNAVAILABLE
                        : ShelterPlacementJournal.PrefixObservation.MATCH, neverStock)
                .isErrAnd(new ShelterWorkReservations.RecoveryRejected(id(2),
                        new ShelterWorkReservations.PrefixRejected(new ShelterPlacementJournal.PrefixCheck(
                                adjacent.plan().cellCount() - 1, ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)))::equals));
        assertEquals(0, budget.reservedBytes());
        var terminal = new java.util.ArrayList<>(List.of(finished));
        var incomplete = new java.util.ArrayList<>(List.of(active));
        var seen = new java.util.concurrent.atomic.AtomicInteger();
        try (var work = ShelterPlacementJournal.recoverCatalogDomain(catalog, budget, MemoryBackend.HEAP,
                incomplete, terminal, (dimension, cell) -> {
                    incomplete.clear();
                    terminal.clear();
                    seen.incrementAndGet();
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, item -> {
                    assertEquals(adjacent.plan().cellCount() + 1, seen.get());
                    return some(190);
                }).ok().toOptional().orElseThrow()) {
            assertEquals(List.of(entry), work.completedSnapshot());
            assertEquals(190, work.reserved(ITEM));
            assertTrue(work.progress(id(1)).isSome());
            assertTrue(work.progress(id(2)).isNone());
            assertTrue(work.reserve(id(3), HOME, id(12), APPROVAL, entry.dimension(), adjacent, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.OVERLAPPING_PLAN::equals));
        }
        assertEquals(0, budget.reservedBytes());
        assertArrayEquals(intact, java.nio.file.Files.readAllBytes(catalog));
        try (var work = ShelterPlacementJournal.recoverCatalogDomain(empty, budget, MemoryBackend.HEAP,
                List.of(), List.of(), neverRead, neverStock).ok().toOptional().orElseThrow()) {
            assertTrue(work.completedSnapshot().isEmpty());
            assertEquals(0, work.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void startupDomainPublishesAllClaimsOrReleasesEntireBudget() {
        var req = requirements();
        var first = recovery(1, 11, req);
        var adjacent = requirements(planAt(new BlockPoint(8, 64, 5)));
        var second = recovery(2, 12, adjacent);
        var orders = List.of(first, second);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> { throw new AssertionError(); };
        PlacementMaterialAvailability.Reader neverStock = item -> { throw new AssertionError(); };
        ShelterPlacementJournal.PrefixReader matches = (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH;
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                java.util.Collections.nCopies(ShelterWorkReservations.CAPACITY + 1, first), neverRead, neverStock)
                .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
        assertEquals(0, budget.reservedBytes());
        assertTrue(ShelterWorkReservations.recoverDomain(new MemoryBudget(1), MemoryBackend.HEAP,
                orders, neverRead, neverStock).isErrAnd(ShelterWorkReservations.MemoryRejected.class::isInstance));
        try (var empty = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(), neverRead, neverStock).ok().toOptional().orElseThrow()) {
            assertEquals(0, empty.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
        var shortage = new ShelterWorkReservations.RecoveryRejected(id(2), new ShelterWorkReservations.Shortage(
                new PlacementMaterialAvailability.Line(ITEM, 190, 189, 1)));
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                orders, matches, item -> some(379)).isErrAnd(shortage::equals));
        assertEquals(0, budget.reservedBytes());
        var duplicate = new ShelterWorkReservations.RecoveryRejected(id(1),
                ShelterWorkReservations.Admission.DUPLICATE_ORDER);
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(first, first), matches, item -> some(380)).isErrAnd(duplicate::equals));
        assertEquals(0, budget.reservedBytes());
        var overlap = new ShelterWorkReservations.RecoveryRejected(id(2),
                ShelterWorkReservations.Admission.OVERLAPPING_PLAN);
        var touching = requirements(planAt(new BlockPoint(7, 64, 5)));
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(first, recovery(2, 12, touching)), neverRead, neverStock).isErrAnd(overlap::equals));
        assertEquals(0, budget.reservedBytes());
        assertTrue(ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(first, recovery(2, 11, adjacent)), neverRead, neverStock)
                .isErrAnd(new ShelterWorkReservations.RecoveryRejected(id(2),
                        ShelterWorkReservations.Admission.WORKER_BUSY)::equals));
        assertEquals(0, budget.reservedBytes());
        var otherDimension = recovery(new ShelterWorkReservations.PendingStep(new ShelterConstructionOrder.Step(
                id(2), HOME, id(12), APPROVAL, 0, req.plan().cellAt(0)), req.costAt(0)), req,
                new NamespacedId("minecraft", "the_nether"));
        try (var separate = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                List.of(first, otherDimension), matches, item -> some(380)).ok().toOptional().orElseThrow()) {
            assertEquals(380, separate.reserved(ITEM));
        }
        assertEquals(0, budget.reservedBytes());
        // A second distinct item may fail after the first provisional claim.
        var otherItem = new NamespacedId("minecraft", "stone");
        var otherRequirements = ShelterMaterialRequirements.resolve(adjacent.plan(), state ->
                some(new PlacementMaterialDemand.Cost(otherItem, 2)), new MemoryBudget(64))
                .ok().toOptional().orElseThrow();
        var distinct = List.of(first, recovery(2, 12, otherRequirements));
        var count = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(IllegalStateException.class, () -> ShelterWorkReservations.recoverDomain(budget,
                MemoryBackend.HEAP, distinct, matches, item -> {
                    count.incrementAndGet();
                    if (item.equals(otherItem)) throw new IllegalStateException("stock read failed");
                    return some(380);
                }));
        assertEquals(2, count.get());
        assertEquals(0, budget.reservedBytes());
        try (var work = ShelterWorkReservations.recoverDomain(budget, MemoryBackend.HEAP,
                orders, matches, item -> some(380)).ok().toOptional().orElseThrow()) {
            assertEquals(ShelterWorkReservations.MEMORY_BYTES, budget.reservedBytes());
            assertEquals(380, work.reserved(ITEM));
            for (var order : orders) {
                assertEquals(1, work.progress(order.plan().order()).toOptional().orElseThrow().verifiedCells());
            }
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void explicitUncertaintyRetainsUnconsumedClaimsAndPreventsPreparedReplay() {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var req = requirements();
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            assertTrue(work.advance(id(1), id(11), APPROVAL, req.plan().cellAt(0).point(),
                    (step, cost) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            var standing = req.plan().cellAt(1).point();
            var prepared = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var rejected = new ShelterWorkReservations.StepRejected(
                    ShelterConstructionOrder.Failure.RECONCILIATION_REQUIRED);
            assertTrue(work.advancePrepared(prepared, id(11), APPROVAL, standing,
                    (step, cost) -> ShelterConstructionOrder.Outcome.UNCERTAIN).isErrAnd(rejected::equals));
            assertEquals(190, work.reserved(ITEM));
            var progress = work.progress(id(1)).toOptional().orElseThrow();
            assertEquals(1, progress.verifiedCells());
            assertEquals(ShelterConstructionOrder.Status.UNCERTAIN, progress.status());
            assertTrue(work.advancePrepared(prepared, id(11), APPROVAL, standing,
                    (step, cost) -> { throw new AssertionError(); }).isErrAnd(rejected::equals));
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), req, item -> some(381))
                    .isErrAnd(error -> error instanceof ShelterWorkReservations.Shortage));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void closedDomainRejectsLookupsAndNewWorkWithoutCallingHost() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var order = id(1);
        var worker = id(11);
        var standing = req.plan().cellAt(0).point();
        var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow();
        work.close();

        assertThrows(IllegalStateException.class, () -> work.progress(order));
        assertThrows(IllegalStateException.class, () -> work.preview(order, worker, APPROVAL, standing));
        assertThrows(IllegalStateException.class, () -> work.cancel(order));
        assertThrows(IllegalStateException.class, () -> work.reserve(order, HOME, worker, APPROVAL, dimensionFor(order), req,
                item -> { throw new AssertionError("closed domain read host stock"); }));
        assertThrows(IllegalStateException.class, () -> work.advance(order, worker, APPROVAL, standing,
                (step, cost) -> { throw new AssertionError("closed domain called native placement"); }));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void closingJournalDomainInvalidatesPreviouslyIssuedHoldForEveryOperation() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var order = id(1);
        var worker = id(11);
        var standing = req.plan().cellAt(0).point();
        var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow();
        ShelterWorkReservations.PlacementHold hold;
        try (work) {
            assertTrue(work.reserve(order, HOME, worker, APPROVAL, dimensionFor(order), req, item -> some(192)).isOk());
            var expected = work.preview(order, worker, APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(expected);
            hold = work.holdJournalPlacement(expected, intent, intent.dimension(), worker, APPROVAL, standing)
                    .ok().toOptional().orElseThrow();
        }
        assertThrows(IllegalStateException.class,
                () -> work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.JOURNAL_SAVED));
        assertThrows(IllegalStateException.class, () -> work.releasePlacement(hold));
        assertThrows(IllegalStateException.class, () -> work.advanceHeld(hold, worker, APPROVAL, standing,
                (step, cost) -> { throw new AssertionError("closed domain called legacy placement"); }));
        assertThrows(IllegalStateException.class, () -> work.advanceJournalPlacement(hold, worker, APPROVAL, standing,
                (intent, step) -> { throw new AssertionError("closed domain called journaled placement"); }));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void ambiguousCommitRetainsClaimsUntilHostReconciliationAndCloseInvalidatesDomain() {
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var req = requirements();
        var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow();
        try (work) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req, item -> some(192)).isOk());
            assertThrows(IllegalStateException.class, () -> work.advance(id(1), id(11), APPROVAL, ORIGIN,
                    (step,cost) -> {throw new IllegalStateException();}));
            assertEquals(192, work.reserved(ITEM));
            assertEquals(ShelterConstructionOrder.Status.UNCERTAIN, work.progress(id(1)).toOptional().orElseThrow().status());
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.UNCERTAIN::equals));
            assertTrue(work.reserve(id(2), HOME, id(12), APPROVAL, dimensionFor(id(2)), req, item -> some(192))
                    .isErrAnd(error -> error instanceof ShelterWorkReservations.Shortage));
        }
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> work.reserved(ITEM));
    }

    @Test
    void unsupportedHostDirectorySyncQuarantinesBeforeNativePlacement(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var plan = new ShelterPlacementJournal.SavedPlan(id(1), HOME, id(11), APPROVAL,
                dimensionFor(id(1)), req);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, plan.dimension(), req, item -> some(192)).isOk());
            var standing = req.plan().cellAt(0).point();
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var session = new ShelterPlacementSession(work);
            var attempts = new java.util.concurrent.atomic.AtomicInteger();
            assertTrue(session.beginFileBacked(step, intent, plan.dimension(), id(11), APPROVAL, standing,
                    pending, receipt, plan, none(), path -> {
                        assertEquals(directory, path);
                        attempts.incrementAndGet();
                        return DirectorySync.Outcome.UNSUPPORTED;
                    }).isOk());
            assertEquals(none(), session.tick().ok().toOptional().orElseThrow());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            var phase = session.tick().ok().toOptional().orElseThrow();
            while (phase.isNone() && System.nanoTime() < deadline) {
                Thread.yield();
                phase = session.tick().ok().toOptional().orElseThrow();
            }
            assertEquals(some(ShelterPlacementProtocol.Phase.QUARANTINED), phase);
            assertTrue(session.advance(id(11), APPROVAL, standing,
                    (value, current) -> fail("unsupported host must not start native placement")).isErr());
            assertEquals(192, work.reserved(ITEM));
            assertEquals(intent, ShelterPlacementJournal.load(pending));
            assertFalse(java.nio.file.Files.exists(receipt));
            assertEquals(1, attempts.get());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void abortingUnmutatedAttemptDrainsJournalAndAllowsSameOrderToResume() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        for (boolean ready : List.of(false, true)) {
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                var standing = req.plan().cellAt(0).point();
                assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req,
                        item -> some(192)).isOk());
                var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
                var intent = journalIntent(step);
                var session = new ShelterPlacementSession(work);
                var requests = new java.util.concurrent.ConcurrentLinkedQueue<ShelterPlacementDispatch.Request>();
                ShelterPlacementIo.Writer writer = request -> {
                    requests.add(request);
                    return ShelterPlacementDispatch.Persistence.DURABLE;
                };
                assertTrue(session.requestAbortBeforeWrite().isErrAnd(
                        ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
                assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer).isOk());
                if (ready) {
                    assertEquals(ShelterPlacementProtocol.Phase.READY, nextPlacementPhase(session));
                }
                assertTrue(session.requestAbortBeforeWrite().isOk());
                assertTrue(session.advance(id(11), APPROVAL, standing, (i, s) -> fail("aborted write"))
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer)
                        .isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
                if (!ready) assertEquals(ShelterPlacementProtocol.Phase.READY, nextPlacementPhase(session));
                assertEquals(ShelterPlacementProtocol.Phase.CLEAR_PENDING, nextPlacementPhase(session));
                assertEquals(ShelterPlacementProtocol.Phase.RELEASED, nextPlacementPhase(session));
                assertFalse(session.stopped());
                assertEquals(List.of(new ShelterPlacementDispatch.SaveIntent(intent),
                        new ShelterPlacementDispatch.RemoveIntent(intent)), List.copyOf(requests));
                assertEquals(192, work.reserved(ITEM));
                assertEquals(0, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
                assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing, writer).isOk());
                assertEquals(ShelterPlacementProtocol.Phase.READY, nextPlacementPhase(session));
                assertTrue(session.advance(id(11), APPROVAL, standing, (i, s) -> {
                    assertTrue(session.requestAbortBeforeWrite().isErrAnd(
                            ShelterWorkReservations.Admission.BUSY::equals));
                    return ShelterWorkReservations.NativeOutcome.APPLIED;
                }).isOk());
                assertTrue(session.requestAbortBeforeWrite().isErrAnd(error -> error.equals(
                        new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.INVALID_PHASE))));
                assertEquals(ShelterPlacementProtocol.Phase.CLEAR_PENDING, nextPlacementPhase(session));
                assertEquals(ShelterPlacementProtocol.Phase.RELEASED, nextPlacementPhase(session));
                assertEquals(190, work.reserved(ITEM));
                assertEquals(1, work.progress(id(1)).toOptional().orElseThrow().verifiedCells());
                assertEquals(5, requests.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void abortingAttemptWithUncertainPersistenceNeverReleasesItsHold() {
        var req = requirements();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var standing = req.plan().cellAt(0).point();
            assertTrue(work.reserve(id(1), HOME, id(11), APPROVAL, dimensionFor(id(1)), req,
                    item -> some(192)).isOk());
            var step = work.preview(id(1), id(11), APPROVAL, standing).ok().toOptional().orElseThrow();
            var intent = journalIntent(step);
            var session = new ShelterPlacementSession(work);
            assertTrue(session.begin(step, intent, intent.dimension(), id(11), APPROVAL, standing,
                    request -> ShelterPlacementDispatch.Persistence.UNCERTAIN).isOk());
            assertTrue(session.requestAbortBeforeWrite().isOk());
            assertEquals(ShelterPlacementProtocol.Phase.QUARANTINED, nextPlacementPhase(session));
            assertTrue(session.requestAbortBeforeWrite().isErrAnd(error -> error.equals(
                    new ShelterWorkReservations.JournalRejected(ShelterPlacementProtocol.Failure.QUARANTINED))));
            assertEquals(192, work.reserved(ITEM));
            assertTrue(work.cancel(id(1)).isErrAnd(ShelterWorkReservations.Admission.BUSY::equals));
            assertFalse(session.stopped());
        }
        assertEquals(0, budget.reservedBytes());
    }

    private static ShelterPlacementProtocol.Phase nextPlacementPhase(ShelterPlacementSession session) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        do {
            var phase = session.tick().ok().toOptional().orElseThrow();
            if (phase.isSome()) return phase.toOptional().orElseThrow();
            Thread.yield();
        } while (System.nanoTime() < deadline);
        return fail("Placement acknowledgement timed out");
    }
}
