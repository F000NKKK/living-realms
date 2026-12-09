package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class PlacementMaterialDemandTest {

    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final NamespacedId SLAB = new NamespacedId("minecraft", "stone_slab");
    private static final SampleBlockState SOLID = new SampleBlockState(STONE, Map.of());
    private static final SampleBlockState SINGLE = new SampleBlockState(SLAB, Map.of("type", "bottom"));
    private static final SampleBlockState DOUBLE = new SampleBlockState(SLAB, Map.of("type", "double"));

    private static RepeatingSampleProfile.StateCount state(SampleBlockState state, int count) {
        return new RepeatingSampleProfile.StateCount(state, count);
    }

    @Test
    void mergesExplicitCostsInItemOrderAndReleasesScratch() {
        var budget = new MemoryBudget(3L * Integer.BYTES);
        var calls = new AtomicInteger();
        var input = new ArrayList<>(List.of(state(DOUBLE, 3), state(SOLID, 4), state(SINGLE, 5)));
        var result = PlacementMaterialDemand.resolve(input, desired -> {
            calls.incrementAndGet();
            // The input is already detached; resolver cannot mutate its traversal.
            input.clear();
            return some(new PlacementMaterialDemand.Cost(desired.block(), desired.equals(DOUBLE) ? 2 : 1));
        }, budget).ok().toOptional().orElseThrow();
        assertEquals(3, calls.get());
        assertEquals(List.of(new PlacementMaterialDemand.ItemCount(STONE, 4),
                new PlacementMaterialDemand.ItemCount(SLAB, 11)), result);
        assertThrows(UnsupportedOperationException.class, result::clear);
        assertEquals(0, budget.reservedBytes());
        assertEquals(3L * Integer.BYTES, budget.peakBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void boundsValidateBeforeResolvingAndEmptyDoesNotAllocate() {
        var budget = new MemoryBudget(16);
        PlacementMaterialDemand.Resolver forbidden = ignored -> fail("invalid input reached resolver");
        assertEquals(List.of(), PlacementMaterialDemand.resolve(List.of(), forbidden, budget)
                .ok().toOptional().orElseThrow());
        assertTrue(PlacementMaterialDemand.resolve(Collections.nCopies(SampleArchiveCodec.MAX_PALETTE + 1,
                state(SOLID, 1)), forbidden, budget).isErrAnd(PlacementMaterialDemand.Admission.LIMIT::equals));
        for (int count : new int[]{-1, 0, SampleArchiveCodec.MAX_BLOCKS + 1}) {
            assertTrue(PlacementMaterialDemand.resolve(List.of(state(SOLID, count)), forbidden, budget)
                    .isErrAnd(PlacementMaterialDemand.Admission.COUNT::equals));
        }
        assertTrue(PlacementMaterialDemand.resolve(List.of(state(SOLID, SampleArchiveCodec.MAX_BLOCKS),
                state(SINGLE, 1)), forbidden, budget).isErrAnd(PlacementMaterialDemand.Admission.COUNT::equals));
        var oversized = new SampleBlockState(new NamespacedId("test",
                "a".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH + 1)), Map.of());
        assertTrue(PlacementMaterialDemand.resolve(List.of(state(SOLID, 1), state(oversized, 1)), forbidden, budget)
                .isErrAnd(PlacementMaterialDemand.Admission.METADATA::equals));
        assertEquals(0, budget.peakBytes());
        assertThrows(NullPointerException.class, () -> PlacementMaterialDemand.resolve(null, forbidden, budget));
        assertThrows(NullPointerException.class, () -> PlacementMaterialDemand.resolve(List.of(), null, budget));
        assertThrows(NullPointerException.class, () -> PlacementMaterialDemand.resolve(List.of(), forbidden, null));
        assertThrows(NullPointerException.class, () -> PlacementMaterialDemand.resolve(
                List.of(state(null, 1)), forbidden, budget));
    }

    @Test
    void memoryDenialUnsupportedAndForeignFailureNeverPublishPartialDemand() {
        var budget = new MemoryBudget(2L * Integer.BYTES);
        var input = List.of(state(SOLID, 2), state(SINGLE, 1));
        var small = new MemoryBudget(2L * Integer.BYTES - 1);
        assertTrue(PlacementMaterialDemand.resolve(input, ignored -> fail("denied scratch"), small)
                .isErrAnd(error -> error instanceof PlacementMaterialDemand.MemoryRejected));
        assertEquals(0, small.reservedBytes());
        assertEquals(new PlacementMaterialDemand.Unsupported(SINGLE), PlacementMaterialDemand.resolve(input,
                desired -> desired.equals(SOLID) ? some(new PlacementMaterialDemand.Cost(STONE, 1)) : none(),
                budget).err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
        var failure = new IllegalStateException("resolver");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                PlacementMaterialDemand.resolve(input, ignored -> { throw failure; }, budget)));
        assertThrows(NullPointerException.class, () -> PlacementMaterialDemand.resolve(input, ignored -> null, budget));
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void exactPaletteAndIdentifierLimitsRemainAdmitted() {
        int palette = SampleArchiveCodec.MAX_PALETTE;
        var budget = new MemoryBudget((long) palette * Integer.BYTES);
        var input = Collections.nCopies(palette, state(SOLID, 1));
        String id = "a".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH);
        var item = new NamespacedId(id, id);
        var result = PlacementMaterialDemand.resolve(input,
                ignored -> some(new PlacementMaterialDemand.Cost(item, 1)), budget)
                .ok().toOptional().orElseThrow();
        assertEquals(List.of(new PlacementMaterialDemand.ItemCount(item, palette)), result);
        assertEquals(0, budget.reservedBytes());
        assertEquals((long) palette * Integer.BYTES, budget.peakBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void maximumCostAndTrustedCostValidation() {
        var budget = new MemoryBudget(Integer.BYTES);
        int max = SampleArchiveCodec.MAX_BLOCKS;
        int cost = PlacementMaterialDemand.MAX_ITEMS_PER_CELL;
        assertEquals(List.of(new PlacementMaterialDemand.ItemCount(STONE, max * cost)),
                PlacementMaterialDemand.resolve(List.of(state(SOLID, max)),
                        ignored -> some(new PlacementMaterialDemand.Cost(STONE, cost)), budget)
                        .ok().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> new PlacementMaterialDemand.Cost(null, 1));
        for (int invalid : new int[]{-1, 0, cost + 1}) {
            assertThrows(IllegalArgumentException.class, () -> new PlacementMaterialDemand.Cost(STONE, invalid));
        }
        String longId = "a".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH + 1);
        assertThrows(IllegalArgumentException.class, () ->
                new PlacementMaterialDemand.Cost(new NamespacedId(longId, "stone"), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new PlacementMaterialDemand.Cost(new NamespacedId("minecraft", longId), 1));
        assertThrows(NullPointerException.class, () -> new PlacementMaterialDemand.Unsupported(null));
        assertThrows(NullPointerException.class, () -> new PlacementMaterialDemand.MemoryRejected(null));
        assertEquals(0, budget.reservedBytes());
    }
}
