package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class StorageStockGroupTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final NamespacedId BRICKS = new NamespacedId("minecraft", "bricks");

    private static StorageStockGroup.Source source(NamespacedId world, int x, int count) {
        var budget = new MemoryBudget(Integer.BYTES);
        var snapshot = StorageStockSnapshot.capture(List.of(new StorageStockSnapshot.Slot(
                STONE, count, StorageStockSnapshot.Role.STORAGE)), budget).ok().toOptional().orElseThrow();
        assertEquals(0, budget.reservedBytes());
        return new StorageStockGroup.Source(world, new BlockPoint(x, 64, 0), snapshot);
    }

    @Test
    void sumsDistinctPhysicalHalvesAndDetachesGroup() {
        var input = new ArrayList<>(List.of(source(WORLD, 0, 5), source(WORLD, 1, 7)));
        var group = StorageStockGroup.capture(WORLD, input).ok().toOptional().orElseThrow();
        input.clear();
        assertEquals(12, group.available(STONE).toOptional().orElseThrow());
        assertEquals(0, group.available(BRICKS).toOptional().orElseThrow());
        assertEquals(List.of(new PlacementMaterialAvailability.Line(STONE, 15, 12, 3)),
                PlacementMaterialAvailability.compare(List.of(new PlacementMaterialDemand.ItemCount(STONE, 15)),
                        group).ok().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> group.available(null));
        assertEquals(0, StorageStockGroup.capture(WORLD, List.of()).ok().toOptional().orElseThrow()
                .available(STONE).toOptional().orElseThrow());
    }

    @Test
    void rejectsDuplicateCrossDimensionAndOverLimitSources() {
        var first = source(WORLD, 0, 5);
        assertTrue(StorageStockGroup.capture(WORLD, List.of(first, source(WORLD, 0, 7)))
                .isErrAnd(StorageStockGroup.Failure.DUPLICATE::equals));
        assertTrue(StorageStockGroup.capture(WORLD, List.of(first, source(OTHER, 1, 7)))
                .isErrAnd(StorageStockGroup.Failure.DIMENSION::equals));
        assertTrue(StorageStockGroup.capture(WORLD, Collections.nCopies(StorageStockGroup.MAX_SOURCES + 1, first))
                .isErrAnd(StorageStockGroup.Failure.LIMIT::equals));
        assertThrows(NullPointerException.class, () -> StorageStockGroup.capture(null, List.of()));
        assertThrows(NullPointerException.class, () -> StorageStockGroup.capture(WORLD, null));
        assertThrows(NullPointerException.class, () -> new StorageStockGroup.Source(null, first.position(), first.snapshot()));
        assertThrows(NullPointerException.class, () -> new StorageStockGroup.Source(WORLD, null, first.snapshot()));
        assertThrows(NullPointerException.class, () -> new StorageStockGroup.Source(WORLD, first.position(), null));
    }

    @Test
    void exactLimitsAreAcceptedAndOverflowIsUnknown() {
        var sources = new ArrayList<StorageStockGroup.Source>();
        for (int i = 0; i < StorageStockGroup.MAX_SOURCES; i++) {
            sources.add(source(WORLD, i, 1));
        }
        assertEquals(StorageStockGroup.MAX_SOURCES, StorageStockGroup.capture(WORLD, sources)
                .ok().toOptional().orElseThrow().available(STONE).toOptional().orElseThrow());
        var first = source(WORLD, 0, Integer.MAX_VALUE - 1);
        assertEquals(Integer.MAX_VALUE, StorageStockGroup.capture(WORLD, List.of(first, source(WORLD, 1, 1)))
                .ok().toOptional().orElseThrow().available(STONE).toOptional().orElseThrow());
        var overflow = StorageStockGroup.capture(WORLD, List.of(first, source(WORLD, 1, 2)))
                .ok().toOptional().orElseThrow();
        assertTrue(overflow.available(STONE).isNone());
        assertTrue(PlacementMaterialAvailability.compare(List.of(new PlacementMaterialDemand.ItemCount(STONE, 1)),
                overflow).isErrAnd(error -> error instanceof PlacementMaterialAvailability.Unavailable));
    }
}
