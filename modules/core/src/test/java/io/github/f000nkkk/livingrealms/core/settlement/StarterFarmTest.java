package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.concurrent.atomic.AtomicInteger;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class StarterFarmTest {
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(40, 80, 40));
    private static final Cuboid FIELD = new Cuboid(new BlockPoint(1, 64, 1), new BlockPoint(4, 64, 2));

    @Test
    void physicalSeedingAndMaturityDetermineLiveReadiness() {
        var empty = StarterFarm.survey(FIELD, TERRITORY, p -> StarterFarm.Cell.EMPTY);
        assertFalse(empty.founded());
        assertEquals(8, empty.cells());
        assertEquals(StarterFarm.Status.NEED_SEEDING, empty.status());
        var planted = StarterFarm.survey(FIELD, TERRITORY, p -> p.z() == 1
                ? (p.x() == 1 ? StarterFarm.Cell.MATURE : StarterFarm.Cell.GROWING) : StarterFarm.Cell.EMPTY);
        assertTrue(planted.founded());
        assertEquals(4, planted.planted());
        assertEquals(1, planted.mature());
        assertFalse(StarterFarm.survey(FIELD, TERRITORY, p -> p.x() == 1
                ? StarterFarm.Cell.GROWING : StarterFarm.Cell.EMPTY).founded());
    }

    @Test
    void unknownOrDamagedTerrainDoesNotGrantReadiness() {
        assertEquals(StarterFarm.Status.UNKNOWN, StarterFarm.survey(FIELD, TERRITORY, p -> p.x() == 4
                ? StarterFarm.Cell.UNKNOWN : StarterFarm.Cell.MATURE).status());
        assertEquals(StarterFarm.Status.INVALID, StarterFarm.survey(FIELD, TERRITORY, p -> p.x() == 4
                ? StarterFarm.Cell.INVALID : StarterFarm.Cell.MATURE).status());
    }

    @Test
    void validatesShapeAndLimitsBeforeReadingTerrain() {
        var reads = new AtomicInteger();
        for (var invalid : java.util.List.of(
                new Cuboid(new BlockPoint(1, 64, 1), new BlockPoint(3, 64, 1)),
                new Cuboid(new BlockPoint(1, 64, 1), new BlockPoint(5, 65, 1)),
                new Cuboid(new BlockPoint(1, 60, 1), new BlockPoint(5, 60, 1)),
                new Cuboid(new BlockPoint(1, 64, 1), new BlockPoint(33, 64, 1)))) {
            assertFalse(StarterFarm.survey(invalid, TERRITORY, p -> {
                reads.incrementAndGet(); return StarterFarm.Cell.MATURE;
            }).founded());
        }
        assertEquals(0, reads.get());
        var max = new Cuboid(new BlockPoint(1, 64, 1), new BlockPoint(32, 64, 1));
        assertTrue(StarterFarm.survey(max, TERRITORY, p -> {
            reads.incrementAndGet(); return StarterFarm.Cell.MATURE;
        }).founded());
        assertEquals(32, reads.get());
    }

    @Test
    void harvestOffersRequireFoundedFieldAndMaturePerimeterCrops() {
        var square = new Cuboid(new BlockPoint(2, 64, 2), new BlockPoint(4, 64, 4));
        var center = new BlockPoint(3, 64, 3);
        assertTrue(StarterFarm.harvestOffers(square, TERRITORY, p ->
                p.equals(center) ? StarterFarm.Cell.MATURE : StarterFarm.Cell.GROWING).isEmpty());
        assertTrue(StarterFarm.harvestOffers(square, TERRITORY, p ->
                p.equals(square.min()) ? StarterFarm.Cell.MATURE : StarterFarm.Cell.EMPTY).isEmpty());
        var offers = StarterFarm.harvestOffers(square, TERRITORY, p ->
                p.equals(square.min()) ? StarterFarm.Cell.MATURE : StarterFarm.Cell.GROWING);
        assertEquals(2, offers.size());
        for (var work : offers) {
            assertEquals(square.min(), work.crop());
            assertFalse(square.contains(work.stance()));
            assertTrue(TERRITORY.contains(work.stance()));
            assertEquals(1, Math.abs(work.crop().x() - work.stance().x())
                    + Math.abs(work.crop().z() - work.stance().z()));
        }
        assertTrue(StarterFarm.harvestOffers(square, TERRITORY, p ->
                p.equals(center) ? StarterFarm.Cell.UNKNOWN : StarterFarm.Cell.MATURE).isEmpty());
    }

    @Test
    void plantingRestoresEmptyRegisteredFieldsWithoutOverwritingCrops() {
        var square = new Cuboid(new BlockPoint(2, 64, 2), new BlockPoint(4, 64, 4));
        var empty = StarterFarm.plantingOffers(square, TERRITORY, p -> StarterFarm.Cell.EMPTY);
        assertEquals(12, empty.size());
        assertTrue(empty.stream().noneMatch(work -> work.crop().equals(new BlockPoint(3, 64, 3))));
        assertTrue(empty.stream().noneMatch(work -> square.contains(work.stance())));
        assertTrue(StarterFarm.harvestOffers(square, TERRITORY, p -> StarterFarm.Cell.EMPTY).isEmpty());
        assertTrue(StarterFarm.plantingOffers(square, TERRITORY, p -> StarterFarm.Cell.GROWING).isEmpty());
        assertEquals(2, StarterFarm.plantingOffers(square, TERRITORY, p ->
                p.equals(square.min()) ? StarterFarm.Cell.EMPTY : StarterFarm.Cell.GROWING).size());
        assertTrue(StarterFarm.plantingOffers(square, TERRITORY, p ->
                p.equals(square.min()) ? StarterFarm.Cell.INVALID : StarterFarm.Cell.EMPTY).isEmpty());
        assertTrue(StarterFarm.plantingOffers(square, TERRITORY, p ->
                p.equals(square.min()) ? StarterFarm.Cell.UNKNOWN : StarterFarm.Cell.EMPTY).isEmpty());
    }

    @Test
    void acceptsOnlyExplicitSupportedCropIdentifiers() {
        for (var crop : StarterFarm.Crop.values()) {
            assertEquals(crop, StarterFarm.Crop.fromId(crop.id()).orElseThrow());
        }
        assertTrue(StarterFarm.Crop.fromId("melon").isEmpty());
        assertTrue(StarterFarm.Crop.fromId("CARROT").isEmpty());
        assertTrue(StarterFarm.Crop.fromId("").isEmpty());
        assertEquals(java.util.List.of("wheat", "carrot", "potato", "beetroot"),
                java.util.Arrays.stream(StarterFarm.Crop.values()).map(StarterFarm.Crop::id).toList());
    }
}
