package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.stream.Collectors;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Observation.*;

final class MinecraftVanillaHomeTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void vanillaReferenceKeepsTheStairEntranceAndCountsDoorsAndBedsOnce() {
        var quote = MinecraftVanillaHome.read().ok().toOptional().orElseThrow();
        assertEquals(7, quote.width());
        assertEquals(7, quote.height());
        assertEquals(7, quote.depth());
        assertEquals(153, quote.blocks());
        assertEquals(Map.of(Items.COBBLESTONE, 43, Items.OAK_PLANKS, 34, Items.OAK_STAIRS, 50,
                Items.STRIPPED_OAK_LOG, 16, Items.BED.white(), 1, Items.OAK_DOOR, 1,
                Items.GLASS_PANE, 3, Items.TORCH, 3),
                quote.items().stream().collect(Collectors.toMap(MinecraftVanillaHome.Need::item,
                        MinecraftVanillaHome.Need::count)));
    }

    @Test
    void exactStatesAndDependentPartsFormOneDeterministicPlan() throws IOException {
        var root = template();
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        assertEquals(plan, MinecraftVanillaHome.plan(root).ok().toOptional().orElseThrow());
        assertEquals(151, plan.placements().size());
        var placed = new HashSet<BlockPos>(plan.groundSupports());
        assertFalse(placed.isEmpty());
        assertTrue(placed.stream().allMatch(pos -> pos.getY() == -1));
        for (var placement : plan.placements()) {
            assertTrue(placed.containsAll(placement.supports()), () -> "Unexpected placement: " + placement);
            for (var cell : placement.cells()) {
                assertTrue(placed.add(cell.point()));
                assertFalse(cell.state().isAir());
                assertFalse(cell.state().is(Blocks.JIGSAW));
                if (cell.point().equals(new BlockPos(0, 0, 3))) {
                    assertTrue(cell.state().is(Blocks.OAK_STAIRS));
                    assertEquals(Direction.EAST, cell.state().getValue(BlockStateProperties.HORIZONTAL_FACING));
                }
            }
        }
        assertEquals(153 + plan.groundSupports().size(), placed.size());
        assertEquals(2, plan.placements().stream().filter(step -> step.cells().size() == 2).count());
        for (var need : plan.quote().items()) {
            assertEquals(need.count(), plan.placements().stream().filter(step -> step.item() == need.item()).count());
        }
        assertThrows(UnsupportedOperationException.class, () -> plan.placements().clear());
    }

    @Test
    void rejectsMissingTorchBackingBeforeAnOrderCanUseTheTemplate() throws IOException {
        var root = template();
        var plan = MinecraftVanillaHome.plan(root).ok().toOptional().orElseThrow();
        var at = plan.placements().stream().filter(step -> step.item() == Items.TORCH)
                .findFirst().orElseThrow().supports().getFirst();
        var palette = root.getListOrEmpty("palette");
        int air = -1;
        for (int i = 0; i < palette.size(); i++) {
            if (palette.getCompoundOrEmpty(i).getStringOr("id", "").equals("minecraft:air")) air = i;
        }
        assertTrue(air >= 0);
        var rows = root.getListOrEmpty("blocks");
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompoundOrEmpty(i);
            var position = row.getListOrEmpty("pos");
            if (position.getIntOr(0, -1) == at.getX() && position.getIntOr(1, -1) == at.getY()
                    && position.getIntOr(2, -1) == at.getZ()) row.putInt("state", air);
        }
        assertTrue(MinecraftVanillaHome.plan(root).isErrAnd(MinecraftVanillaHome.Failure.INVALID_TEMPLATE::equals));
    }

    @Test
    void rejectsDuplicateCellsAndMissingOrMismatchedBedHalf() throws IOException {
        var duplicate = template();
        var rows = duplicate.getListOrEmpty("blocks");
        rows.set(1, rows.get(0));
        assertTrue(MinecraftVanillaHome.plan(duplicate).isErrAnd(MinecraftVanillaHome.Failure.INVALID_TEMPLATE::equals));

        var orphan = template();
        var palette = orphan.getListOrEmpty("palette");
        int air = -1;
        int head = -1;
        for (int i = 0; i < palette.size(); i++) {
            var tag = palette.getCompoundOrEmpty(i);
            String id = tag.getStringOr("id", "");
            if (id.equals("minecraft:air")) air = i;
            if (id.equals("minecraft:white_bed") && tag.getCompoundOrEmpty("properties").getStringOr("part", "").equals("head")) {
                head = i;
            }
        }
        assertTrue(air >= 0 && head >= 0);
        rows = orphan.getListOrEmpty("blocks");
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompoundOrEmpty(i);
            if (row.getIntOr("state", -1) == head) row.putInt("state", air);
        }
        assertTrue(MinecraftVanillaHome.plan(orphan).isErrAnd(MinecraftVanillaHome.Failure.INVALID_TEMPLATE::equals));
    }

    @Test
    void refusesToTreatAnUnknownConnectorOrPaletteCellAsEmptyConstruction() throws IOException {
        var connector = template();
        var rows = connector.getListOrEmpty("blocks");
        for (int i = 0; i < rows.size(); i++) {
            var tag = rows.getCompoundOrEmpty(i).getCompound("nbt");
            if (tag.isPresent()) tag.orElseThrow().putString("final_state", "minecraft:air");
        }
        assertTrue(MinecraftVanillaHome.plan(connector).isErrAnd(MinecraftVanillaHome.Failure.UNSUPPORTED_BLOCK::equals));

        var outside = template();
        outside.getListOrEmpty("blocks").getCompoundOrEmpty(0)
                .getListOrEmpty("pos").set(0, IntTag.valueOf(-1));
        assertTrue(MinecraftVanillaHome.plan(outside).isErrAnd(MinecraftVanillaHome.Failure.INVALID_TEMPLATE::equals));
    }

    @Test
    void choosesOneLevelAboveGrassOnSparseFoundationWithLowerLanding() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var origin = new BlockPoint(3, 10, 4);
        var ground = new HashSet<BlockPoint>();
        for (var support : plan.groundSupports()) {
            ground.add(new BlockPoint(origin.x() + support.getX(), origin.y() - 1, origin.z() + support.getZ()));
        }
        assertTrue(ground.size() < 49);
        ground.add(new BlockPoint(2, 8, 7));
        var selection = new Cuboid(new BlockPoint(3, 9, 4), new BlockPoint(9, 9, 10));
        var territory = new Cuboid(new BlockPoint(-5, 0, -5), new BlockPoint(18, 30, 18));
        assertEquals(origin, MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> ground.contains(at) ? SUPPORT : CLEAR).ok().toOptional().orElseThrow().origin());
    }

    @Test
    void refusesRoofObstaclesAndDistinguishesUnavailableGround() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var selection = new Cuboid(new BlockPoint(3, 9, 4), new BlockPoint(9, 9, 10));
        var territory = new Cuboid(new BlockPoint(-5, 0, -5), new BlockPoint(18, 30, 18));
        assertTrue(MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> at.equals(new BlockPoint(3, 15, 4)) ? BLOCKED : at.y() <= 9 ? SUPPORT : CLEAR)
                .isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
        assertTrue(MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> at.y() == 9 ? UNAVAILABLE : CLEAR).isErrAnd(ShelterSiteSearch.Failure.INCOMPLETE::equals));
    }

    @Test
    void refusesWrongFootprintAndWestLandingOutsideTheTerritoryWithoutAnyReads() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var selection = new Cuboid(new BlockPoint(3, 9, 4), new BlockPoint(9, 9, 10));
        var territory = new Cuboid(new BlockPoint(3, 0, -5), new BlockPoint(18, 30, 18));
        assertTrue(MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> fail("No reads outside territory")).isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
        assertTrue(MinecraftVanillaHomeSite.find(plan, new Cuboid(selection.min(), selection.min()), territory,
                at -> fail("No reads for a wrong-size footprint"))
                .isErrAnd(ShelterSiteSearch.Failure.INVALID_CANDIDATES::equals));
    }

    @Test
    void foundationsReachGroundAndAreOrderedBottomFirst() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var selection = new Cuboid(new BlockPoint(3, 10, 4), new BlockPoint(9, 10, 10));
        var territory = new Cuboid(new BlockPoint(-5, 0, -5), new BlockPoint(18, 30, 18));
        var shaft = new BlockPoint(3, 9, 7);
        var bottom = new BlockPoint(3, 8, 7);
        var prepared = MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> at.equals(shaft) || at.equals(bottom) ? CLEAR : at.y() < 10 ? SUPPORT : CLEAR)
                .ok().toOptional().orElseThrow();
        assertEquals(selection.min(), prepared.origin());
        assertEquals(java.util.List.of(bottom, shaft), prepared.foundation());
        assertEquals(2, prepared.maxDepth());
        assertThrows(UnsupportedOperationException.class, () -> prepared.foundation().clear());
    }

    @Test
    void rejectsFoundationWithNoGroundInBudgetOrWithFluidOrObstruction() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var selection = new Cuboid(new BlockPoint(3, 10, 4), new BlockPoint(9, 10, 10));
        var territory = new Cuboid(new BlockPoint(-5, -12, -5), new BlockPoint(18, 30, 18));
        assertTrue(MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> at.y() <= 0 ? SUPPORT : CLEAR).isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
        assertTrue(MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> at.y() == 8 ? BLOCKED : at.y() <= 7 ? SUPPORT : CLEAR)
                .isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
    }

    @Test
    void cutsOnlyShallowSoilTopFirstWithoutRemovingGroundSupports() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var selection = new Cuboid(new BlockPoint(3, 10, 4), new BlockPoint(9, 10, 10));
        var territory = new Cuboid(new BlockPoint(-5, 0, -5), new BlockPoint(18, 30, 18));
        var lower = new BlockPoint(5, 10, 7);
        var upper = new BlockPoint(5, 11, 7);
        var cut = MinecraftVanillaHomeSite.find(plan, selection, territory,
                at -> at.equals(lower) || at.equals(upper) || at.y() < 10 ? CLEARABLE : CLEAR)
                .ok().toOptional().orElseThrow();
        assertEquals(selection.min(), cut.origin());
        assertEquals(java.util.List.of(upper, lower), cut.excavation());
        assertTrue(cut.foundation().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> cut.excavation().clear());
    }

    @Test
    void refusesHighSoilAndNeverTreatsPlayerBlocksAsExcavatable() {
        var plan = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var selection = new Cuboid(new BlockPoint(3, 10, 4), new BlockPoint(9, 10, 10));
        var territory = new Cuboid(new BlockPoint(-5, 0, -5), new BlockPoint(18, 30, 18));
        assertTrue(MinecraftVanillaHomeSite.find(plan, selection, territory, at -> at.y() < 10
                || at.equals(new BlockPoint(5, 13, 7)) ? CLEARABLE : CLEAR)
                .isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
        assertTrue(MinecraftVanillaHomeSite.excavatable(Blocks.DIRT.defaultBlockState()));
        assertTrue(MinecraftVanillaHomeSite.excavatable(Blocks.GRASS_BLOCK.defaultBlockState()));
        assertFalse(MinecraftVanillaHomeSite.excavatable(Blocks.BRICKS.defaultBlockState()));
        assertFalse(MinecraftVanillaHomeSite.excavatable(Blocks.CHEST.defaultBlockState()));
        assertFalse(MinecraftVanillaHomeSite.excavatable(Blocks.WATER.defaultBlockState()));
    }

    @Test
    void mixedDemandAddsFoundationAndCountsPairedFurnitureOnce() {
        var house = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var origin = new BlockPoint(3, 10, 4);
        var site = new MinecraftVanillaHomeSite.Site(origin, new BlockPoint(2, 10, 7),
                java.util.List.of(new BlockPoint(3, 8, 7), new BlockPoint(3, 9, 7)), java.util.List.of(), 2);
        var work = MinecraftVanillaHomeWorkPlan.at(house, site, testTerritory()).ok().toOptional().orElseThrow();
        assertEquals(153, work.placements().size());
        var bottom = work.placements().getFirst();
        assertEquals(new BlockPoint(3, 7, 7), bottom.supports().getFirst());
        assertEquals(new BlockPoint(3, 8, 7), bottom.cells().getFirst().point());
        assertEquals(bottom.cells().getFirst().point(), work.placements().get(1).supports().getFirst());
        assertEquals(155, work.placements().stream().mapToInt(step -> step.cells().size()).sum());
        assertEquals(2, work.placements().stream().filter(step -> step.cells().size() == 2).count());
        var demand = work.demand();
        var rows = io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability.compare(demand,
                id -> io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(switch (id.path()) {
                    case "cobblestone" -> 44;
                    case "glass_pane" -> 2;
                    default -> 64;
                })).ok().toOptional().orElseThrow();
        assertEquals(8, rows.size());
        assertEquals(153, rows.stream().mapToInt(row -> row.required()).sum());
        assertEquals(2, rows.stream().mapToInt(row -> row.missing()).sum());
        assertEquals(45, rows.stream().filter(row -> row.item().path().equals("cobblestone")).findFirst().orElseThrow().required());
        assertEquals(1, rows.stream().filter(row -> row.item().path().equals("oak_door")).findFirst().orElseThrow().required());
        assertEquals(1, rows.stream().filter(row -> row.item().path().equals("white_bed")).findFirst().orElseThrow().required());
    }

    @Test
    void preparedWorkRefusesFloatingFillReversedCutsAndCoordinateOverflow() {
        var house = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var origin = new BlockPoint(3, 10, 4);
        var landing = new BlockPoint(2, 10, 7);
        var lower = new BlockPoint(3, 8, 7);
        var upper = new BlockPoint(3, 9, 7);
        var cut = new BlockPoint(3, 10, 7);
        var cutAbove = new BlockPoint(3, 11, 7);
        var none = java.util.List.<BlockPoint>of();
        for (var site : java.util.List.of(
                new MinecraftVanillaHomeSite.Site(origin, landing, java.util.List.of(lower), none, 2),
                new MinecraftVanillaHomeSite.Site(origin, landing, java.util.List.of(upper, lower), none, 2),
                new MinecraftVanillaHomeSite.Site(origin, landing, none, java.util.List.of(cut, cutAbove), 0))) {
            assertTrue(MinecraftVanillaHomeWorkPlan.at(house, site, testTerritory())
                    .isErrAnd(MinecraftVanillaHomeWorkPlan.Failure.INVALID_PLAN::equals));
        }
        var highX = new BlockPoint(Integer.MAX_VALUE - 3, 10, 4);
        var extreme = new Cuboid(testTerritory().min(), new BlockPoint(Integer.MAX_VALUE, 30, 18));
        assertTrue(MinecraftVanillaHomeWorkPlan.at(house,
                new MinecraftVanillaHomeSite.Site(highX, highX, none, none, 0), extreme)
                .isErrAnd(MinecraftVanillaHomeWorkPlan.Failure.OUTSIDE::equals));

        var accepted = new MinecraftVanillaHomeSite.Site(origin, landing,
                java.util.List.of(lower, upper), java.util.List.of(cutAbove, cut), 2);
        var work = MinecraftVanillaHomeWorkPlan.at(house, accepted, testTerritory()).ok().toOptional().orElseThrow();
        assertEquals(accepted.excavation(), work.excavation());
        assertTrue(work.placements().stream().anyMatch(group -> group.cells().getFirst().point().equals(cut)
                && group.supports().contains(upper)));
        assertThrows(UnsupportedOperationException.class, () -> work.placements().clear());
    }

    @Test
    void wholeHouseHasGroundedSlicesAndOnlyClosesEntranceAfterTheRoof() {
        var house = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var origin = new BlockPoint(3, 10, 4);
        var landing = new BlockPoint(2, 10, 7);
        var site = new MinecraftVanillaHomeSite.Site(origin, landing, java.util.List.of(), java.util.List.of(), 0);
        var work = MinecraftVanillaHomeWorkPlan.at(house, site, testTerritory()).ok().toOptional().orElseThrow();
        assertEquals(151, work.placements().size());
        assertEquals(153, work.placements().stream().mapToInt(g -> g.cells().size()).sum());
        assertEquals(java.util.List.of(10, 11, 12, 13, 14, 15, 16),
                work.slices().stream().filter(s -> s.phase() == MinecraftVanillaHomeSlices.Phase.STRUCTURE)
                        .map(MinecraftVanillaHomeSlices.Slice::y).toList());
        assertEquals(3, work.slices().stream().filter(slice -> slice.needsElevatedStance(landing)).count());
        var closure = work.slices().getLast();
        assertEquals(MinecraftVanillaHomeSlices.Phase.CLOSE_ENTRANCE, closure.phase());
        assertEquals(Items.OAK_DOOR, closure.placements().getFirst().item());
        assertEquals(2, closure.placements().getFirst().cells().size());
        assertEquals(1, closure.placements().size());

        var prior = new HashSet<BlockPoint>();
        for (var point : house.groundSupports()) {
            prior.add(new BlockPoint(origin.x() + point.getX(), origin.y() + point.getY(), origin.z() + point.getZ()));
        }
        for (var step : work.placements()) {
            assertFalse(step.supports().isEmpty());
            assertTrue(prior.containsAll(step.supports()), () -> "unmet dependency: " + step);
            for (var cell : step.cells()) assertTrue(prior.add(cell.point()));
        }
    }

    @Test
    void disconnectedOverhangDoesNotInventScaffoldingOrACompletedSlice() {
        var point = new BlockPoint(3, 12, 4);
        var state = Blocks.OAK_PLANKS.defaultBlockState();
        var group = new MinecraftVanillaHomeWorkPlan.Placement(Items.OAK_PLANKS,
                java.util.List.of(new MinecraftVanillaHomeWorkPlan.Cell(point, state)), java.util.List.of());
        assertTrue(MinecraftVanillaHomeSlices.order(java.util.List.of(group),
                        java.util.Set.of(new BlockPoint(3, 10, 4)), 10)
                .isErrAnd(MinecraftVanillaHomeSlices.Failure.DISCONNECTED::equals));
        assertTrue(MinecraftVanillaHomeSlices.order(java.util.List.of(group),
                        java.util.Set.of(new BlockPoint(3, 11, 4)), 10)
                .isErrAnd(MinecraftVanillaHomeSlices.Failure.ENTRANCE::equals));
    }

    private static Cuboid testTerritory() {
        return new Cuboid(new BlockPoint(-5, 0, -5), new BlockPoint(18, 30, 18));
    }

    private static CompoundTag template() throws IOException {
        try (var input = StructureTemplate.class.getResourceAsStream(
                "/data/minecraft/structure/village/plains/houses/plains_small_house_1.nbt")) {
            assertNotNull(input);
            return NbtIo.readCompressed(input, NbtAccounter.create(1L << 20));
        }
    }
}
