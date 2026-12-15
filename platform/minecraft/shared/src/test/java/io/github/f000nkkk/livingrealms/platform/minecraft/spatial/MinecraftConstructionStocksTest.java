package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;

import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MinecraftConstructionStocksTest {

    private static final UUID ID = new UUID(0, 1);
    private static final UUID FOUNDER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(9, 9, 9));
    private static final BlockPoint BARREL = new BlockPoint(3, 5, 7);
    private static final Settlement SETTLEMENT = new Settlement(ID, FOUNDER, WORLD, TERRITORY, new Revision(1));

    @Test
    void archivesExactPositionAndRefusesCrossOwnerDimensionAndTerritory() {
        var stocks = new MinecraftConstructionStocks();
        assertTrue(stocks.source(SETTLEMENT).isNone());
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assign(SETTLEMENT, BARREL));
        assertEquals(MinecraftConstructionStocks.Change.SAME, stocks.assign(SETTLEMENT, BARREL));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED,
                stocks.assign(SETTLEMENT, new BlockPoint(10, 5, 7)));
        var encoded = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow();
        var recovered = MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(BARREL, recovered.source(SETTLEMENT).toOptional().orElseThrow());

        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(1));
        var wrongDimension = new Settlement(ID, FOUNDER, new NamespacedId("minecraft", "the_nether"),
                TERRITORY, new Revision(1));
        var movedTerritory = new Settlement(ID, FOUNDER, WORLD,
                new Cuboid(new BlockPoint(4, 0, 0), TERRITORY.max()), new Revision(2));
        for (var wrong : new Settlement[]{wrongOwner, wrongDimension, movedTerritory}) {
            assertTrue(recovered.source(wrong).isNone());
        }
    }

    @Test
    void enforcesCapacityWithoutPreventingReplacementOfAnExistingEntry() {
        var stocks = new MinecraftConstructionStocks();
        for (int ordinal = 1; ordinal <= 256; ordinal++) {
            var settlement = new Settlement(new UUID(0, ordinal), FOUNDER, WORLD, TERRITORY, new Revision(1));
            assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assign(settlement, BARREL));
        }
        var over = new Settlement(new UUID(0, 257), FOUNDER, WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assign(over, BARREL));
        var moved = new BlockPoint(3, 5, 8);
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assign(SETTLEMENT, moved));
        assertEquals(moved, stocks.source(SETTLEMENT).toOptional().orElseThrow());

        var json = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow().getAsJsonObject();
        var rows = json.getAsJsonArray("sources");
        var extra = rows.get(0).deepCopy().getAsJsonObject();
        extra.add("settlement", JsonOps.INSTANCE.createIntList(
                java.util.stream.IntStream.of(0, 0, 0, 257)));
        rows.add(extra);
        assertTrue(MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent());
    }

    @Test
    void explicitQuarrySurvivesReloadAndSameDepotButNotChangedAuthority() {
        var stocks = new MinecraftConstructionStocks();
        var area = new Cuboid(new BlockPoint(6, 3, 5), new BlockPoint(8, 4, 6));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignQuarry(SETTLEMENT, area));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assign(SETTLEMENT, BARREL));
        assertTrue(stocks.quarry(SETTLEMENT).isNone());
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assignQuarry(SETTLEMENT, area));
        assertEquals(MinecraftConstructionStocks.Change.SAME, stocks.assignQuarry(SETTLEMENT, area));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignQuarry(SETTLEMENT,
                Cuboid.between(BARREL, BARREL)));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignQuarry(SETTLEMENT,
                new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(9, 9, 9))));
        var saved = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow();
        var recovered = MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(area, recovered.quarry(SETTLEMENT).toOptional().orElseThrow());
        assertEquals(MinecraftConstructionStocks.Change.SAME, recovered.assign(SETTLEMENT, BARREL));
        assertEquals(area, recovered.quarry(SETTLEMENT).toOptional().orElseThrow());
        var changedOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(2));
        var smaller = new Settlement(ID, FOUNDER, WORLD,
                new Cuboid(TERRITORY.min(), new BlockPoint(5, 9, 9)), new Revision(2));
        assertTrue(recovered.quarry(changedOwner).isNone());
        assertEquals(BARREL, recovered.source(smaller).toOptional().orElseThrow());
        assertTrue(recovered.quarry(smaller).isNone());
        var moved = new BlockPoint(3, 5, 8);
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, recovered.assign(SETTLEMENT, moved));
        assertTrue(recovered.quarry(SETTLEMENT).isNone());
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, recovered.assign(SETTLEMENT, BARREL));
        assertTrue(recovered.quarry(SETTLEMENT).isNone());
    }

    @Test
    void workshopAndQuarryRemainBoundToTheSameDepotWithoutOverlapping() {
        var stocks = new MinecraftConstructionStocks();
        var bench = new BlockPoint(4, 5, 7);
        var quarry = new Cuboid(new BlockPoint(6, 3, 5), new BlockPoint(8, 4, 6));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignWorkshop(SETTLEMENT, bench));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assign(SETTLEMENT, BARREL));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignWorkshop(SETTLEMENT, BARREL));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assignWorkshop(SETTLEMENT, bench));
        assertEquals(MinecraftConstructionStocks.Change.SAME, stocks.assignWorkshop(SETTLEMENT, bench));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignQuarry(SETTLEMENT,
                Cuboid.between(new BlockPoint(4, 2, 7), new BlockPoint(4, 3, 7))));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assignQuarry(SETTLEMENT, quarry));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED,
                stocks.assignWorkshop(SETTLEMENT, new BlockPoint(6, 6, 5)));
        var saved = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow();
        var recovered = MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(bench, recovered.workshop(SETTLEMENT).toOptional().orElseThrow());
        assertEquals(quarry, recovered.quarry(SETTLEMENT).toOptional().orElseThrow());
        assertEquals(MinecraftConstructionStocks.Change.SAME, recovered.assign(SETTLEMENT, BARREL));
        assertEquals(bench, recovered.workshop(SETTLEMENT).toOptional().orElseThrow());
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(2));
        assertTrue(recovered.workshop(wrongOwner).isNone());
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED,
                recovered.assign(SETTLEMENT, new BlockPoint(3, 5, 8)));
        assertTrue(recovered.workshop(SETTLEMENT).isNone());
        assertTrue(recovered.quarry(SETTLEMENT).isNone());
    }

    @Test
    void confirmedGroveSurvivesReloadWithoutSharingInfrastructureColumns() {
        var stocks = new MinecraftConstructionStocks();
        var grove = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 6, 2));
        var quarry = new Cuboid(new BlockPoint(6, 3, 5), new BlockPoint(8, 4, 6));
        var bench = new BlockPoint(4, 5, 7);
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignGrove(SETTLEMENT, grove));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assign(SETTLEMENT, BARREL));
        assertTrue(stocks.grove(SETTLEMENT).isNone());
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignGrove(SETTLEMENT,
                new Cuboid(new BlockPoint(2, 0, 6), new BlockPoint(4, 6, 8))));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assignGrove(SETTLEMENT, grove));
        assertEquals(MinecraftConstructionStocks.Change.SAME, stocks.assignGrove(SETTLEMENT, grove));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignQuarry(SETTLEMENT,
                new Cuboid(new BlockPoint(1, 0, 1), new BlockPoint(1, 1, 1))));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignWorkshop(SETTLEMENT,
                new BlockPoint(1, 9, 1)));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assignQuarry(SETTLEMENT, quarry));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED, stocks.assignWorkshop(SETTLEMENT, bench));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED, stocks.assignGrove(SETTLEMENT,
                new Cuboid(new BlockPoint(6, 0, 4), new BlockPoint(8, 6, 6))));
        var saved = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow();
        var recovered = MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(grove, recovered.grove(SETTLEMENT).toOptional().orElseThrow());
        assertEquals(quarry, recovered.quarry(SETTLEMENT).toOptional().orElseThrow());
        assertEquals(bench, recovered.workshop(SETTLEMENT).toOptional().orElseThrow());
        assertEquals(MinecraftConstructionStocks.Change.SAME, recovered.assign(SETTLEMENT, BARREL));
        assertEquals(grove, recovered.grove(SETTLEMENT).toOptional().orElseThrow());
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(2));
        assertTrue(recovered.grove(wrongOwner).isNone());
        var smaller = new Settlement(ID, FOUNDER, WORLD,
                new Cuboid(new BlockPoint(3, 0, 0), TERRITORY.max()), new Revision(2));
        assertTrue(recovered.grove(smaller).isNone());
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED,
                recovered.assign(SETTLEMENT, new BlockPoint(3, 5, 8)));
        assertTrue(recovered.grove(SETTLEMENT).isNone());
    }

    @Test
    void clearedRootsSurviveReloadAndOnlyConfirmedPlantingRetiresThem() {
        var stocks = new MinecraftConstructionStocks();
        var grove = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 6, 3));
        var first = new BlockPoint(1, 1, 1);
        var second = new BlockPoint(1, 1, 2);
        stocks.assign(SETTLEMENT, BARREL);
        stocks.assignGrove(SETTLEMENT, grove);
        assertEquals(MinecraftConstructionStocks.Change.REFUSED,
                stocks.recordClearedRoot(SETTLEMENT, BARREL, grove, grove.min()));
        assertEquals(MinecraftConstructionStocks.Change.REFUSED,
                stocks.recordClearedRoot(SETTLEMENT, first, grove, first));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED,
                stocks.recordClearedRoot(SETTLEMENT, BARREL, grove, first));
        assertEquals(MinecraftConstructionStocks.Change.SAME,
                stocks.recordClearedRoot(SETTLEMENT, BARREL, grove, first));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED,
                stocks.recordClearedRoot(SETTLEMENT, BARREL, grove, second));
        assertEquals(MinecraftConstructionStocks.Change.SAME, stocks.assignGrove(SETTLEMENT, grove));
        var encoded = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow();
        var recovered = MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(java.util.List.of(first, second), recovered.clearedRoots(SETTLEMENT));
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(2));
        assertTrue(recovered.clearedRoots(wrongOwner).isEmpty());
        assertEquals(MinecraftConstructionStocks.Change.REFUSED,
                recovered.recordPlantedRoot(wrongOwner, BARREL, grove, first));
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED,
                recovered.recordPlantedRoot(SETTLEMENT, BARREL, grove, first));
        assertEquals(MinecraftConstructionStocks.Change.SAME,
                recovered.recordPlantedRoot(SETTLEMENT, BARREL, grove, first));
        assertEquals(java.util.List.of(second), recovered.clearedRoots(SETTLEMENT));
        var malformed = encoded.deepCopy().getAsJsonObject();
        var roots = malformed.getAsJsonArray("sources").get(0).getAsJsonObject()
                .getAsJsonObject("grove").getAsJsonArray("cleared_roots");
        roots.add(roots.get(0).deepCopy());
        assertTrue(MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, malformed).error().isPresent());
        assertEquals(MinecraftConstructionStocks.Change.ASSIGNED,
                recovered.assignGrove(SETTLEMENT, new Cuboid(new BlockPoint(6, 0, 0), new BlockPoint(8, 6, 2))));
        assertTrue(recovered.clearedRoots(SETTLEMENT).isEmpty());
    }

    @Test
    void rejectsDuplicateSavedIdentities() {
        var stocks = new MinecraftConstructionStocks();
        stocks.assign(SETTLEMENT, BARREL);
        var encoded = MinecraftConstructionStocks.CODEC.encodeStart(JsonOps.INSTANCE, stocks).getOrThrow()
                .getAsJsonObject();
        var rows = encoded.getAsJsonArray("sources");
        rows.add(rows.get(0).deepCopy());
        assertTrue(MinecraftConstructionStocks.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
    }
}
