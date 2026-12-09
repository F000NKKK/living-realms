package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.StorageStockSnapshot.Role.*;
import static org.junit.jupiter.api.Assertions.*;

final class StorageStockSnapshotTest {

    private static final NamespacedId BRICKS = new NamespacedId("minecraft", "bricks");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final NamespacedId COAL = new NamespacedId("minecraft", "coal");

    private static StorageStockSnapshot.Slot slot(NamespacedId item, int count, StorageStockSnapshot.Role role) {
        return new StorageStockSnapshot.Slot(item, count, role);
    }

    @Test
    void combinesStorageAndOutputButProtectsInputFuelAndTransit() {
        var input = new ArrayList<>(List.of(slot(STONE, 5, STORAGE), slot(STONE, 3, STORAGE),
                slot(STONE, 2, PRODUCTION_OUTPUT), slot(STONE, 11, PRODUCTION_INPUT),
                slot(COAL, 4, FUEL), slot(STONE, 7, TRANSIT), slot(BRICKS, 6, PRODUCTION_OUTPUT)));
        var budget = new MemoryBudget((long) input.size() * Integer.BYTES);
        var snapshot = StorageStockSnapshot.capture(input, budget).ok().toOptional().orElseThrow();
        input.clear();
        assertEquals(10, snapshot.available(STONE).toOptional().orElseThrow());
        assertEquals(6, snapshot.available(BRICKS).toOptional().orElseThrow());
        assertEquals(0, snapshot.available(COAL).toOptional().orElseThrow());
        assertEquals(List.of(new PlacementMaterialAvailability.Line(BRICKS, 7, 6, 1),
                        new PlacementMaterialAvailability.Line(STONE, 10, 10, 0)),
                PlacementMaterialAvailability.compare(List.of(new PlacementMaterialDemand.ItemCount(BRICKS, 7),
                        new PlacementMaterialDemand.ItemCount(STONE, 10)), snapshot)
                        .ok().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
        assertEquals(7L * Integer.BYTES, budget.peakBytes());
        assertEquals(0, budget.snapshot().activeReservations());
        assertThrows(NullPointerException.class, () -> snapshot.available(null));
    }

    @Test
    void admitsExactBoundsAndEmptyWithoutMemory() {
        var emptyBudget = new MemoryBudget(0);
        var empty = StorageStockSnapshot.capture(List.of(), emptyBudget).ok().toOptional().orElseThrow();
        assertEquals(0, empty.available(STONE).toOptional().orElseThrow());
        assertEquals(0, emptyBudget.peakBytes());
        int limit = StorageStockSnapshot.MAX_SLOTS;
        var budget = new MemoryBudget((long) limit * Integer.BYTES);
        String id = "a".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH);
        var item = new NamespacedId(id, id);
        var snapshot = StorageStockSnapshot.capture(Collections.nCopies(limit, slot(item, 1, STORAGE)), budget)
                .ok().toOptional().orElseThrow();
        assertEquals(limit, snapshot.available(item).toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
        var maximum = StorageStockSnapshot.capture(List.of(slot(STONE, Integer.MAX_VALUE - 1, STORAGE),
                slot(STONE, 1, STORAGE)), budget).ok().toOptional().orElseThrow();
        assertEquals(Integer.MAX_VALUE, maximum.available(STONE).toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsMalformedInputAndDeniedScratchWithoutRetainingStock() {
        var budget = new MemoryBudget(2L * Integer.BYTES - 1);
        assertTrue(StorageStockSnapshot.capture(Collections.nCopies(StorageStockSnapshot.MAX_SLOTS + 1,
                slot(STONE, 1, STORAGE)), budget).isErrAnd(StorageStockSnapshot.Admission.LIMIT::equals));
        for (int invalid : new int[]{-1, 0}) {
            assertTrue(StorageStockSnapshot.capture(List.of(slot(STONE, invalid, STORAGE)), budget)
                    .isErrAnd(StorageStockSnapshot.Admission.COUNT::equals));
        }
        assertTrue(StorageStockSnapshot.capture(List.of(slot(STONE, Integer.MAX_VALUE, STORAGE),
                slot(BRICKS, 1, FUEL)), budget).isErrAnd(StorageStockSnapshot.Admission.COUNT::equals));
        String longId = "a".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH + 1);
        for (var item : List.of(new NamespacedId(longId, "stone"), new NamespacedId("minecraft", longId))) {
            assertTrue(StorageStockSnapshot.capture(List.of(slot(item, 1, STORAGE)), budget)
                    .isErrAnd(StorageStockSnapshot.Admission.METADATA::equals));
        }
        assertTrue(StorageStockSnapshot.capture(List.of(slot(STONE, 1, STORAGE), slot(BRICKS, 1, PRODUCTION_OUTPUT)),
                budget).isErrAnd(error -> error instanceof StorageStockSnapshot.MemoryRejected));
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.peakBytes());
        assertEquals(0, budget.snapshot().activeReservations());
        assertThrows(NullPointerException.class, () -> StorageStockSnapshot.capture(null, budget));
        assertThrows(NullPointerException.class, () -> StorageStockSnapshot.capture(List.of(), null));
        assertThrows(NullPointerException.class, () -> StorageStockSnapshot.capture(List.of(slot(null, 1, STORAGE)), budget));
        assertThrows(NullPointerException.class, () -> StorageStockSnapshot.capture(List.of(slot(STONE, 1, null)), budget));
    }
}
