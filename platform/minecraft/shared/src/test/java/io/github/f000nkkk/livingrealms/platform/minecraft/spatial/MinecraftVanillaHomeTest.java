package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.stream.Collectors;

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

    private static CompoundTag template() throws IOException {
        try (var input = StructureTemplate.class.getResourceAsStream(
                "/data/minecraft/structure/village/plains/houses/plains_small_house_1.nbt")) {
            assertNotNull(input);
            return NbtIo.readCompressed(input, NbtAccounter.create(1L << 20));
        }
    }
}
