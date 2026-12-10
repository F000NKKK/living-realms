package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ConstructionPaletteTest {

    private static final NamespacedId MINERAL = tag("material/mineral");
    private static final NamespacedId WOOD = tag("material/wood");
    private static final NamespacedId WALL = tag("construction/wall");
    private static final NamespacedId RAW = tag("processing/raw_stone");
    private static final NamespacedId SLAB = tag("processing/slabs");
    private static final Set<NamespacedId> REQUIRED = Set.of(WALL, RAW);

    private static NamespacedId tag(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static NamespacedId block(String path) {
        return new NamespacedId("minecraft", path);
    }

    private static ConstructionPalette.Candidate row(String path, NamespacedId family,
            Set<NamespacedId> tags, int stock, boolean safe) {
        return new ConstructionPalette.Candidate(block(path), family, tags, stock, safe);
    }

    private static ConstructionPalette.Candidate mineral(String path, int stock) {
        return row(path, MINERAL, REQUIRED, stock, true);
    }

    private static ConstructionPalette.Allocation amount(String path, int count) {
        return new ConstructionPalette.Allocation(block(path), count);
    }

    @Test
    void filtersAllAxesAndUsesStableMainMaterialWithBoundedAccents() {
        var rows = List.of(mineral("stone", 80), mineral("andesite", 80),
                mineral("cobblestone", 20),
                row("oak_planks", WOOD, REQUIRED, 1000, true),
                row("cactus", MINERAL, REQUIRED, 1000, false),
                row("stone_slab", MINERAL, Set.of(WALL, SLAB), 1000, true),
                row("granite", MINERAL, Set.of(RAW), 1000, true),
                mineral("diorite", 0));
        var plan = ConstructionPalette.select(MINERAL, REQUIRED, 100, rows).ok().toOptional().orElseThrow();
        assertEquals(List.of(amount("andesite", 75), amount("stone", 25)), plan);
        assertEquals(plan, ConstructionPalette.select(MINERAL, REQUIRED, 100,
                rows.reversed()).ok().toOptional().orElseThrow());
        assertThrows(UnsupportedOperationException.class, () -> plan.add(amount("wood", 1)));
        assertEquals(List.of(amount("oak_planks", 100)),
                ConstructionPalette.select(WOOD, REQUIRED, 100, rows).ok().toOptional().orElseThrow());
    }

    @Test
    void exactStockSingleBlockAndMaximumThreeAccents() {
        var plan = ConstructionPalette.select(MINERAL, REQUIRED, 100,
                List.of(mineral("stone", 94), mineral("andesite", 3), mineral("diorite", 2),
                        mineral("granite", 1), mineral("tuff", 1))).ok().toOptional().orElseThrow();
        assertEquals(List.of(amount("stone", 94), amount("andesite", 3), amount("diorite", 2),
                amount("granite", 1)), plan);
        assertEquals(List.of(amount("stone", 3)), ConstructionPalette.select(MINERAL, REQUIRED, 3,
                List.of(mineral("stone", 3), mineral("andesite", 1))).ok().toOptional().orElseThrow());
        assertEquals(List.of(amount("stone", 100)), ConstructionPalette.select(MINERAL, REQUIRED, 100,
                List.of(mineral("stone", 100))).ok().toOptional().orElseThrow());
        assertEquals(List.of(amount("stone", 8), amount("andesite", 2)),
                ConstructionPalette.select(MINERAL, REQUIRED, 10,
                        List.of(mineral("stone", 8), mineral("andesite", 2))).ok().toOptional().orElseThrow());
    }

    @Test
    void insufficientNeverMixesFamiliesOrExceedsStock() {
        assertEquals(ConstructionPalette.Failure.INSUFFICIENT_STOCK,
                ConstructionPalette.select(MINERAL, REQUIRED, 100, List.of()).err().toOptional().orElseThrow());
        assertEquals(ConstructionPalette.Failure.INSUFFICIENT_STOCK,
                ConstructionPalette.select(MINERAL, REQUIRED, 100,
                        List.of(mineral("stone", 74), mineral("andesite", 50),
                                row("oak_planks", WOOD, REQUIRED, 1000, true))).err().toOptional().orElseThrow());
        assertEquals(ConstructionPalette.Failure.INSUFFICIENT_STOCK,
                ConstructionPalette.select(MINERAL, REQUIRED, 100,
                        List.of(mineral("stone", 94), mineral("andesite", 5))).err().toOptional().orElseThrow());
    }

    @Test
    void boundsDuplicatesAndImmutableMetadata() {
        var tags = new HashSet<>(REQUIRED);
        var row = row("stone", MINERAL, tags, ConstructionPalette.MAX_DEMAND, true);
        tags.clear();
        assertEquals(REQUIRED, row.tags());
        assertEquals(block("stone"), row.block());
        assertEquals(MINERAL, row.family());
        assertEquals(ConstructionPalette.MAX_DEMAND, row.available());
        assertTrue(row.safe());
        assertThrows(UnsupportedOperationException.class, () -> row.tags().clear());
        assertThrows(IllegalArgumentException.class, () -> mineral("stone", -1));
        assertThrows(NullPointerException.class, () -> row(null, MINERAL, REQUIRED, 1, true));
        assertThrows(NullPointerException.class, () -> row("stone", null, REQUIRED, 1, true));
        assertThrows(NullPointerException.class, () -> row("stone", MINERAL, null, 1, true));
        assertThrows(NullPointerException.class, () -> ConstructionPalette.select(null, REQUIRED, 1, List.of()));
        assertThrows(NullPointerException.class, () -> ConstructionPalette.select(MINERAL, null, 1, List.of()));
        assertThrows(NullPointerException.class, () -> ConstructionPalette.select(MINERAL, REQUIRED, 1, null));
        for (int invalid : new int[]{-1, 0, ConstructionPalette.MAX_DEMAND + 1}) {
            assertEquals(ConstructionPalette.Failure.INVALID_DEMAND,
                    ConstructionPalette.select(MINERAL, REQUIRED, invalid, List.of(row)).err().toOptional().orElseThrow());
        }
        assertEquals(List.of(amount("stone", ConstructionPalette.MAX_DEMAND)),
                ConstructionPalette.select(MINERAL, REQUIRED, ConstructionPalette.MAX_DEMAND,
                        List.of(row)).ok().toOptional().orElseThrow());
        assertEquals(ConstructionPalette.Failure.DUPLICATE_BLOCK,
                ConstructionPalette.select(MINERAL, REQUIRED, 1, List.of(row, row)).err().toOptional().orElseThrow());
        var rows = new ArrayList<ConstructionPalette.Candidate>();
        for (int i = 0; i < ConstructionPalette.MAX_CANDIDATES; i++) rows.add(mineral("variant_" + i, 1));
        assertTrue(ConstructionPalette.select(MINERAL, REQUIRED, 1, rows).isOk());
        rows.add(row);
        assertEquals(ConstructionPalette.Failure.CAPACITY,
                ConstructionPalette.select(MINERAL, REQUIRED, 1, rows).err().toOptional().orElseThrow());
    }
}
