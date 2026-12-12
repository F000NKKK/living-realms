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
            buffers.get(i / 27).set(move.targetSlot(), origin.set(i, none()));
            assertTrue(plan.nextToBuffer(i, new ShelterStorageRelocation.Observation(source, origin), observed.get()).isNone());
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
            restoredSlots.set(i, buffers.get(i / 27).set(move.sourceSlot(), none()));
            assertTrue(plan.nextToRestored(i, new ShelterStorageRelocation.Observation(target, restoredSlots),
                    observed.get()).isNone());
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
}
