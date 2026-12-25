package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterStorageRelocationTest {
    private static final NamespacedId CHEST = new NamespacedId("minecraft", "chest");
    private static final NamespacedId BARREL = new NamespacedId("minecraft", "barrel");
    private static final Cuboid WORK = new Cuboid(new BlockPoint(0, 64, 0), new BlockPoint(4, 67, 4));
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-10, 63, -10), new BlockPoint(18, 72, 18));
    private static final ShelterStorageRelocation.Stack STACK = new ShelterStorageRelocation.Stack(
            new NamespacedId("minecraft", "stone"), 64, "ab".repeat(32));

    private static ShelterStorageRelocation.Site doubleChest(int x) {
        return new ShelterStorageRelocation.Site(CHEST, new Cuboid(new BlockPoint(x, 64, 1),
                new BlockPoint(x + 1, 64, 1)), 54);
    }

    private static ShelterStorageRelocation.Site barrel(int x) {
        var at = new BlockPoint(x, 64, 1);
        return new ShelterStorageRelocation.Site(BARREL, new Cuboid(at, at), 27);
    }

    private static List<Option<ShelterStorageRelocation.Stack>> slots(int size, int full) {
        var result = new ArrayList<Option<ShelterStorageRelocation.Stack>>(Collections.nCopies(size, none()));
        for (int i = 0; i < full; i++) result.set(i, some(STACK));
        return result;
    }

    @Test
    void fullDoubleChestUsesTwoTemporaryBarrelsAndRestoresOriginalSlots() {
        var source = doubleChest(1);
        var original = new ShelterStorageRelocation.Observation(source, slots(54, 54));
        var target = doubleChest(7);
        var a = barrel(10);
        var b = barrel(11);
        var budget = new MemoryBudget(5000);
        var plan = ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(a, b, barrel(12)), budget)
                .ok().toOptional().orElseThrow();
        assertEquals(List.of(a, b), plan.buffers());
        assertEquals(54, plan.transfers().size());
        assertEquals(new ShelterStorageRelocation.Transfer(26, 0, 26), plan.transfers().get(26));
        assertEquals(new ShelterStorageRelocation.Transfer(27, 1, 0), plan.transfers().get(27));
        var emptySource = new ShelterStorageRelocation.Observation(source, slots(54, 0));
        var fullBuffers = List.of(new ShelterStorageRelocation.Observation(a, slots(27, 27)),
                new ShelterStorageRelocation.Observation(b, slots(27, 27)));
        assertFalse(plan.canRemoveOriginal(original, fullBuffers));
        assertTrue(plan.canRemoveOriginal(emptySource, fullBuffers));
        var emptyBuffers = List.of(new ShelterStorageRelocation.Observation(a, slots(27, 0)),
                new ShelterStorageRelocation.Observation(b, slots(27, 0)));
        var restored = new ShelterStorageRelocation.Observation(target, slots(54, 54));
        assertFalse(plan.canRemoveBuffers(restored, fullBuffers));
        assertTrue(plan.canRemoveBuffers(restored, emptyBuffers));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void selectsEachOfTheTwoLegsOnlyFromTheIndependentlyConfirmedPrefix() {
        var source = doubleChest(1);
        var target = doubleChest(7);
        var a = barrel(10);
        var b = barrel(11);
        var origin = slots(54, 54);
        var emerald = new ShelterStorageRelocation.Stack(new NamespacedId("minecraft", "emerald"), 7, "91".repeat(32));
        origin.set(27, some(emerald));
        var originalState = new ShelterStorageRelocation.Observation(source, origin);
        var plan = ShelterStorageRelocation.plan(originalState, WORK, TERRITORY, target, List.of(a, b),
                new MemoryBudget(5000)).ok().toOptional().orElseThrow();
        var buffers = List.of(slots(27, 0), slots(27, 0));
        java.util.function.Supplier<List<ShelterStorageRelocation.Observation>> observed = () -> List.of(
                new ShelterStorageRelocation.Observation(a, buffers.get(0)),
                new ShelterStorageRelocation.Observation(b, buffers.get(1)));
        for (int i = 0; i < 54; i++) {
            var sourceNow = new ShelterStorageRelocation.Observation(source, origin);
            assertTrue(plan.nextToBuffer(i + 1, sourceNow, observed.get()).isNone());
            var move = plan.nextToBuffer(i, sourceNow, observed.get()).toOptional().orElseThrow();
            assertEquals(source, move.source());
            assertEquals(i, move.sourceSlot());
            assertEquals(i == 27 ? emerald : STACK, move.expected());
            assertFalse(plan.matchesBufferedMove(i, move, sourceNow, observed.get()));
            buffers.get(i / 27).set(move.targetSlot(), origin.set(i, none()));
            var after = new ShelterStorageRelocation.Observation(source, origin);
            assertTrue(plan.matchesBufferedMove(i, move, after, observed.get()));
            assertTrue(plan.nextToBuffer(i, after, observed.get()).isNone());
        }
        assertTrue(plan.canRemoveOriginal(new ShelterStorageRelocation.Observation(source, origin), observed.get()));
        var restoredSlots = slots(54, 0);
        for (int i = 0; i < 54; i++) {
            var restored = new ShelterStorageRelocation.Observation(target, restoredSlots);
            assertTrue(plan.nextToRestored(i + 1, restored, observed.get()).isNone());
            var move = plan.nextToRestored(i, restored, observed.get()).toOptional().orElseThrow();
            assertEquals(target, move.target());
            assertEquals(i, move.targetSlot());
            assertEquals(i == 27 ? emerald : STACK, move.expected());
            assertFalse(plan.matchesRestoredMove(i, move, restored, observed.get()));
            restoredSlots.set(i, buffers.get(i / 27).set(move.sourceSlot(), none()));
            var after = new ShelterStorageRelocation.Observation(target, restoredSlots);
            assertTrue(plan.matchesRestoredMove(i, move, after, observed.get()));
            assertTrue(plan.nextToRestored(i, after, observed.get()).isNone());
        }
        assertEquals(originalState.slots(), restoredSlots);
        assertTrue(plan.canRemoveBuffers(new ShelterStorageRelocation.Observation(target, restoredSlots), observed.get()));
    }

    @Test
    void unrelatedSlotsAndChangedFingerprintsPreventTheNextMove() {
        var source = doubleChest(1);
        var target = doubleChest(7);
        var buffer = barrel(10);
        var contents = slots(54, 2);
        var sourceView = new ShelterStorageRelocation.Observation(source, contents);
        var plan = ShelterStorageRelocation.plan(sourceView, WORK, TERRITORY, target, List.of(buffer),
                new MemoryBudget(5000)).ok().toOptional().orElseThrow();
        var foreignBuffer = new ShelterStorageRelocation.Observation(barrel(11), slots(27, 0));
        assertTrue(plan.nextToBuffer(0, sourceView, List.of(foreignBuffer)).isNone());
        var extra = slots(27, 0);
        extra.set(26, some(STACK));
        assertTrue(plan.nextToBuffer(0, sourceView, List.of(new ShelterStorageRelocation.Observation(buffer, extra))).isNone());
        var changed = new ShelterStorageRelocation.Stack(STACK.item(), STACK.count(), "cd".repeat(32));
        var all = slots(27, 2);
        all.set(1, some(changed));
        assertTrue(plan.nextToRestored(0, new ShelterStorageRelocation.Observation(target, slots(54, 0)),
                List.of(new ShelterStorageRelocation.Observation(buffer, all))).isNone());
    }

    @Test
    void refusesLossExtrasAndDifferentComponentsEvenWhenTheItemTypeAndCountMatch() {
        var source = doubleChest(1);
        var originalSlots = slots(54, 1);
        originalSlots.set(50, some(STACK));
        var original = new ShelterStorageRelocation.Observation(source, originalSlots);
        var target = doubleChest(7);
        var buffer = barrel(10);
        var plan = ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(buffer),
                new MemoryBudget(5000)).ok().toOptional().orElseThrow();
        assertEquals(List.of(0, 50), plan.transfers().stream().map(ShelterStorageRelocation.Transfer::originalSlot).toList());
        var emptySource = new ShelterStorageRelocation.Observation(source, slots(54, 0));
        var other = slots(27, 2);
        other.set(1, some(new ShelterStorageRelocation.Stack(STACK.item(), STACK.count(), "cd".repeat(32))));
        for (var wrong : List.of(other, slots(27, 1), slots(27, 3))) {
            assertFalse(plan.canRemoveOriginal(emptySource,
                    List.of(new ShelterStorageRelocation.Observation(buffer, wrong))));
        }
        assertFalse(plan.canRemoveBuffers(new ShelterStorageRelocation.Observation(target, slots(54, 2)),
                List.of(new ShelterStorageRelocation.Observation(buffer, slots(27, 0)))));
    }

    @Test
    void exactSlotEvidenceDistinguishesACompletedMoveFromDuplicationOrLoss() {
        var source = doubleChest(1);
        var target = barrel(10);
        var one = new ShelterStorageRelocation.Observation(source, slots(54, 1));
        var empty1 = new ShelterStorageRelocation.Observation(source, slots(54, 0));
        var empty2 = new ShelterStorageRelocation.Observation(target, slots(27, 0));
        var transferred = new ShelterStorageRelocation.Observation(target, slots(27, 1));
        var move = ShelterStorageRelocation.prepareSlotMove(one, 0, empty2, 0).toOptional().orElseThrow();
        assertEquals(ShelterStorageRelocation.SlotState.UNCHANGED, move.classify(one, empty2));
        assertEquals(ShelterStorageRelocation.SlotState.APPLIED, move.classify(empty1, transferred));
        assertEquals(ShelterStorageRelocation.SlotState.DUPLICATED, move.classify(one, transferred));
        assertEquals(ShelterStorageRelocation.SlotState.MISSING, move.classify(empty1, empty2));
        assertEquals(ShelterStorageRelocation.SlotState.CONFLICT, move.classify(one,
                new ShelterStorageRelocation.Observation(barrel(11), slots(27, 0))));
        var difference = slots(27, 1);
        difference.set(0, some(new ShelterStorageRelocation.Stack(STACK.item(), STACK.count(), "ff".repeat(32))));
        assertEquals(ShelterStorageRelocation.SlotState.CONFLICT, move.classify(empty1,
                new ShelterStorageRelocation.Observation(target, difference)));
        assertTrue(ShelterStorageRelocation.prepareSlotMove(one, 0, transferred, 0).isNone());
        assertTrue(ShelterStorageRelocation.prepareSlotMove(empty1, 0, empty2, 0).isNone());
    }

    @Test
    void neverReturnsAPartialOrOverlappingRelocation() {
        var original = new ShelterStorageRelocation.Observation(doubleChest(1), slots(54, 54));
        var target = doubleChest(7);
        var budget = new MemoryBudget(5000);
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(barrel(10)), budget)
                .isErrAnd(ShelterStorageRelocation.Failure.CAPACITY::equals));
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(barrel(7)), budget)
                .isErrAnd(ShelterStorageRelocation.Failure.INVALID_DESTINATION::equals));
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, barrel(10), List.of(), budget)
                .isErrAnd(ShelterStorageRelocation.Failure.INVALID_DESTINATION::equals));
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(), new MemoryBudget(0))
                .isErrAnd(ShelterStorageRelocation.Failure.MEMORY_REFUSED::equals));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void storageContractsRejectEachMalformedFieldWithoutCreatingAMove() {
        var source = doubleChest(1);
        var target = barrel(10);
        var at = new BlockPoint(0, 64, 0);
        var cell = new Cuboid(at, at);
        for (int count : new int[]{0, -1, StorageStockSnapshot.MAX_SLOTS + 1}) {
            assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.Site(CHEST, cell, count));
        }
        assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.Site(CHEST,
                new Cuboid(at, new BlockPoint(0, 65, 0)), 1));
        assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.Site(CHEST,
                new Cuboid(at, new BlockPoint(2, 64, 0)), 1));
        assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.Stack(STACK.item(), 0, STACK.componentsDigest()));
        for (var digest : List.of("a", "g".repeat(64), "A".repeat(64), "/".repeat(64), ":".repeat(64))) {
            assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.Stack(STACK.item(), 1, digest));
        }
        assertEquals(1, new ShelterStorageRelocation.Stack(STACK.item(), 1, "09af".repeat(16)).count());
        assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.Observation(source, slots(53, 0)));
        var from = new ShelterStorageRelocation.Observation(source, slots(54, 1));
        var to = new ShelterStorageRelocation.Observation(target, slots(27, 0));
        for (int[] indices : new int[][]{{-1,0},{54,0},{0,-1},{0,27}}) {
            assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.SlotMove(
                    source, indices[0], target, indices[1], STACK));
            assertTrue(ShelterStorageRelocation.prepareSlotMove(from, indices[0], to, indices[1]).isNone());
        }
        assertThrows(IllegalArgumentException.class, () -> new ShelterStorageRelocation.SlotMove(source, 0, source, 1, STACK));
        assertTrue(ShelterStorageRelocation.prepareSlotMove(from, 0, from, 1).isNone());
        var move = ShelterStorageRelocation.prepareSlotMove(from, 0, to, 0).toOptional().orElseThrow();
        var changed = new ShelterStorageRelocation.Stack(STACK.item(), 63, STACK.componentsDigest());
        var wrongSource = slots(54, 1);
        wrongSource.set(0, some(changed));
        var wrongTarget = slots(27, 1);
        wrongTarget.set(0, some(changed));
        assertEquals(ShelterStorageRelocation.SlotState.CONFLICT, move.classify(
                new ShelterStorageRelocation.Observation(doubleChest(2), slots(54, 1)), to));
        assertEquals(ShelterStorageRelocation.SlotState.CONFLICT, move.classify(
                new ShelterStorageRelocation.Observation(source, wrongSource), to));
        assertEquals(ShelterStorageRelocation.SlotState.CONFLICT, move.classify(from,
                new ShelterStorageRelocation.Observation(target, wrongTarget)));
    }

    @Test
    void invalidSourceDestinationAndOverlappingBuffersNeverRetainPlanningMemory() {
        var original = new ShelterStorageRelocation.Observation(doubleChest(1), slots(54, 1));
        var target = doubleChest(7);
        var budget = new MemoryBudget(5000);
        var outside = new ShelterStorageRelocation.Observation(doubleChest(7), slots(54, 1));
        var clipped = new Cuboid(new BlockPoint(-10, 63, -10), new BlockPoint(1, 72, 18));
        assertTrue(ShelterStorageRelocation.plan(outside, WORK, TERRITORY, target, List.of(), budget)
                .isErrAnd(ShelterStorageRelocation.Failure.INVALID_SOURCE::equals));
        assertTrue(ShelterStorageRelocation.plan(original, WORK, clipped, target, List.of(), budget)
                .isErrAnd(ShelterStorageRelocation.Failure.INVALID_SOURCE::equals));
        for (var bad : List.of(new ShelterStorageRelocation.Site(CHEST, target.footprint(), 27),
                new ShelterStorageRelocation.Site(CHEST, barrel(10).footprint(), 54),
                doubleChest(3), doubleChest(18), doubleChest(-11))) {
            assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, bad, List.of(), budget)
                    .isErrAnd(ShelterStorageRelocation.Failure.INVALID_DESTINATION::equals));
            assertEquals(0, budget.reservedBytes());
        }
        for (var bad : List.of(List.of(barrel(4)), List.of(barrel(19)), List.of(barrel(10), barrel(10)),
                java.util.Collections.nCopies(17, barrel(10)))) {
            assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, bad, budget)
                    .isErrAnd(ShelterStorageRelocation.Failure.INVALID_DESTINATION::equals));
            assertEquals(0, budget.reservedBytes());
        }
        var empty = new ShelterStorageRelocation.Observation(original.site(), slots(54, 0));
        var plan = ShelterStorageRelocation.plan(empty, WORK, TERRITORY, target, List.of(), budget)
                .ok().toOptional().orElseThrow();
        assertTrue(plan.transfers().isEmpty());
        assertTrue(plan.buffers().isEmpty());
        assertTrue(plan.canRemoveOriginal(empty, List.of()));
        assertTrue(plan.canRemoveBuffers(new ShelterStorageRelocation.Observation(target, slots(54, 0)), List.of()));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void relocationRejectsWrongCursorAndSourceOrDestinationIdentityAndExtraSlots() {
        var source = doubleChest(1);
        var target = doubleChest(7);
        var buffer = barrel(10);
        var original = new ShelterStorageRelocation.Observation(source, slots(54, 1));
        var budget = new MemoryBudget(5000);
        var plan = ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(buffer), budget)
                .ok().toOptional().orElseThrow();
        var emptyBuffer = List.of(new ShelterStorageRelocation.Observation(buffer, slots(27, 0)));
        var fullBuffer = List.of(new ShelterStorageRelocation.Observation(buffer, slots(27, 1)));
        var emptyTarget = new ShelterStorageRelocation.Observation(target, slots(54, 0));
        var foreign = new ShelterStorageRelocation.Observation(doubleChest(12), slots(54, 1));
        assertTrue(plan.nextToBuffer(-1, original, emptyBuffer).isNone());
        assertTrue(plan.nextToRestored(-1, emptyTarget, fullBuffer).isNone());
        assertTrue(plan.nextToBuffer(0, foreign, emptyBuffer).isNone());
        assertTrue(plan.nextToRestored(0, foreign, fullBuffer).isNone());
        assertFalse(plan.canRemoveOriginal(foreign, fullBuffer));
        assertFalse(plan.canRemoveBuffers(foreign, emptyBuffer));
        assertTrue(plan.nextToBuffer(0, original, List.of()).isNone());
        assertTrue(plan.nextToRestored(0, emptyTarget, List.of()).isNone());
        assertFalse(plan.canRemoveBuffers(new ShelterStorageRelocation.Observation(target, slots(54, 1)), List.of()));
        var extra = slots(54, 1);
        extra.set(53, some(STACK));
        assertTrue(plan.nextToBuffer(0, new ShelterStorageRelocation.Observation(source, extra), emptyBuffer).isNone());
        var changed = slots(54, 1);
        changed.set(0, some(new ShelterStorageRelocation.Stack(STACK.item(), 1, STACK.componentsDigest())));
        assertTrue(plan.nextToBuffer(0, new ShelterStorageRelocation.Observation(source, changed), emptyBuffer).isNone());
        assertTrue(plan.nextToBuffer(0, original, emptyBuffer).isSome());
        assertTrue(plan.nextToRestored(0, emptyTarget, fullBuffer).isSome());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void buffersCannotOverlapThePartOfTheOriginalChestOutsideTheWorkFootprint() {
        var source = doubleChest(4);
        var original = new ShelterStorageRelocation.Observation(source, slots(54, 1));
        var target = doubleChest(7);
        var budget = new MemoryBudget(5000);
        // Only x=4 intersects WORK; the second half at x=5 must remain protected too.
        assertFalse(WORK.intersects(barrel(5).footprint()));
        assertTrue(source.footprint().intersects(barrel(5).footprint()));
        assertEquals(ShelterStorageRelocation.Failure.INVALID_DESTINATION,
                ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(barrel(5)), budget)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, List.of(barrel(6)), budget).isOk());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void releasesPlanningReservationWhenCandidateReadFails() {
        var original = new ShelterStorageRelocation.Observation(doubleChest(1), slots(54, 1));
        var budget = new MemoryBudget(5000);
        var candidates = new java.util.AbstractList<ShelterStorageRelocation.Site>() {
            @Override public int size() { return 2; }

            @Override public ShelterStorageRelocation.Site get(int index) {
                if (index == 0) return barrel(10);
                assertTrue(budget.reservedBytes() > 0);
                throw new IllegalStateException("Candidate snapshot lost");
            }
        };
        assertThrows(IllegalStateException.class, () -> ShelterStorageRelocation.plan(
                original, WORK, TERRITORY, doubleChest(7), candidates, budget));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void maximumCandidateListSelectsLargestFirstWithinExactScratchBudget() {
        var original = new ShelterStorageRelocation.Observation(doubleChest(1), slots(54, 28));
        var target = doubleChest(7);
        var candidates = new ArrayList<ShelterStorageRelocation.Site>();
        for (int x = -10; x < 0; x++) candidates.add(barrel(x));
        for (int x = 10; x < 15; x++) candidates.add(barrel(x));
        var largest = doubleChest(17);
        candidates.add(largest);
        assertEquals(16, candidates.size());
        int bytes = (original.site().slots() + candidates.size()) * 64;
        var shortBudget = new MemoryBudget(bytes - 1);
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, candidates, shortBudget)
                .isErrAnd(ShelterStorageRelocation.Failure.MEMORY_REFUSED::equals));
        assertEquals(0, shortBudget.reservedBytes());
        var budget = new MemoryBudget(bytes);
        var plan = ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, candidates, budget)
                .ok().toOptional().orElseThrow();
        assertEquals(List.of(largest), plan.buffers());
        assertEquals(28, plan.transfers().size());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void postMoveEvidenceBindsTheExactStepAndAllUnrelatedSlots() {
        var source = doubleChest(4);
        var target = doubleChest(7);
        var buffer = barrel(10);
        var contents = slots(54, 0);
        contents.set(53, some(STACK));
        var original = new ShelterStorageRelocation.Observation(source, contents);
        var budget = new MemoryBudget(5000);
        var buffers = List.of(buffer);
        // The restored chest must also avoid the half of the source outside WORK.
        assertTrue(ShelterStorageRelocation.plan(original, WORK, TERRITORY, doubleChest(5), buffers, budget)
                .isErrAnd(ShelterStorageRelocation.Failure.INVALID_DESTINATION::equals));
        var plan = ShelterStorageRelocation.plan(original, WORK, TERRITORY, target, buffers, budget)
                .ok().toOptional().orElseThrow();
        var emptySource = new ShelterStorageRelocation.Observation(source, slots(54, 0));
        var emptyTarget = new ShelterStorageRelocation.Observation(target, slots(54, 0));
        var restored = new ShelterStorageRelocation.Observation(target, contents);
        var empty = List.of(new ShelterStorageRelocation.Observation(buffer, slots(27, 0)));
        var full = List.of(new ShelterStorageRelocation.Observation(buffer, slots(27, 1)));
        var outbound = plan.nextToBuffer(0, original, empty).toOptional().orElseThrow();
        var inbound = plan.nextToRestored(0, emptyTarget, full).toOptional().orElseThrow();
        assertEquals(53, outbound.sourceSlot());
        assertEquals(53, inbound.targetSlot());
        assertTrue(plan.matchesBufferedMove(0, outbound, emptySource, full));
        assertTrue(plan.matchesRestoredMove(0, inbound, restored, empty));
        for (int cursor : new int[]{-1, 1, Integer.MAX_VALUE}) {
            assertFalse(plan.matchesBufferedMove(cursor, outbound, emptySource, full));
            assertFalse(plan.matchesRestoredMove(cursor, inbound, restored, empty));
        }
        assertFalse(plan.matchesBufferedMove(0, outbound, emptyTarget, full));
        assertFalse(plan.matchesRestoredMove(0, inbound, original, empty));
        assertFalse(plan.matchesBufferedMove(0, inbound, emptySource, full));
        assertFalse(plan.matchesRestoredMove(0, outbound, restored, empty));
        var changed = new ShelterStorageRelocation.Stack(STACK.item(), STACK.count(), "cd".repeat(32));
        assertFalse(plan.matchesBufferedMove(0, new ShelterStorageRelocation.SlotMove(
                source, 53, buffer, 0, changed), emptySource, full));
        assertFalse(plan.matchesRestoredMove(0, new ShelterStorageRelocation.SlotMove(
                buffer, 0, target, 53, changed), restored, empty));
        var extra = slots(27, 1);
        extra.set(26, some(STACK));
        assertFalse(plan.matchesBufferedMove(0, outbound, emptySource,
                List.of(new ShelterStorageRelocation.Observation(buffer, extra))));
        contents.set(0, some(STACK));
        assertFalse(plan.matchesRestoredMove(0, inbound,
                new ShelterStorageRelocation.Observation(target, contents), empty));
        assertEquals(0, budget.reservedBytes());
    }
}
