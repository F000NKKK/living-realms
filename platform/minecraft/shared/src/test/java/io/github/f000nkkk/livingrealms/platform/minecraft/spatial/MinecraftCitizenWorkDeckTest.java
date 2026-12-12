package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.HashMap;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.BLOCKED;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.CANDIDATE;
import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftCitizenSpawnProbe.Usage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MinecraftCitizenWorkDeckTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void acceptsStableDryDeckOnlyWithClearBodyAndHead() {
        var air = Blocks.AIR.defaultBlockState();
        var stone = Blocks.STONE.defaultBlockState();
        assertEquals(CANDIDATE, MinecraftCitizenSpawnProbe.terrain(stone, air, air, WORK_DECK));
        var deck = Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 6);
        var wet = deck.setValue(ScaffoldingBlock.WATERLOGGED, true);
        var collapsing = deck.setValue(ScaffoldingBlock.DISTANCE, ScaffoldingBlock.STABILITY_MAX_DISTANCE);
        assertEquals(CANDIDATE, MinecraftCitizenSpawnProbe.terrain(deck, air, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(deck, air, air, SPAWN));
        assertFalse(MinecraftCitizenSpawnProbe.isUsableScaffolding(wet));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(wet, air, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(wet, air, air, TRAVEL));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(stone, wet, air, TRAVEL));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(stone, air, wet, TRAVEL));
        assertTrue(MinecraftCitizenSpawnProbe.isUsableScaffolding(deck));
        assertFalse(MinecraftCitizenSpawnProbe.isUsableScaffolding(collapsing));
        assertFalse(MinecraftCitizenSpawnProbe.isUsableScaffolding(stone));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(collapsing, air, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(deck, deck, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(deck, air, deck, WORK_DECK));
        assertEquals(CANDIDATE, MinecraftCitizenSpawnProbe.terrain(deck, deck, deck, TRAVEL));
    }

    @Test
    void refusesLostAnchorBeforeVanillaUpdatesCachedDistance() {
        var world = new HashMap<BlockPos, BlockState>();
        var support = new MinecraftScaffoldSupport(world::get);
        var deck = scaffold(2);
        var anchor = new BlockPos(-1, 60, 0);
        world.put(new BlockPos(0, 62, 0), scaffold(1));
        world.put(new BlockPos(-1, 62, 0), scaffold(0));
        world.put(new BlockPos(-1, 61, 0), scaffold(0));
        world.put(anchor, Blocks.COBBLESTONE.defaultBlockState());
        assertTrue(support.confirmed(1, 62, 0, deck));
        world.put(anchor, Blocks.AIR.defaultBlockState());
        assertFalse(support.confirmed(1, 62, 0, deck));
        world.remove(anchor);
        assertFalse(support.confirmed(1, 62, 0, deck));
        world.put(anchor, Blocks.COBBLESTONE.defaultBlockState());
        assertTrue(support.confirmed(1, 62, 0, deck));
    }

    @Test
    void acceptsAnotherVerifiedBranchButNotAnEqualDistanceLoop() {
        var world = new HashMap<BlockPos, BlockState>();
        var support = new MinecraftScaffoldSupport(world::get);
        var deck = scaffold(1);
        world.put(new BlockPos(0, 61, 1), scaffold(1));
        assertFalse(support.confirmed(0, 61, 0, deck));
        world.put(new BlockPos(0, 61, -1), scaffold(0));
        world.put(new BlockPos(0, 61, 1), scaffold(0).setValue(ScaffoldingBlock.WATERLOGGED, true));
        world.put(new BlockPos(0, 60, 1), Blocks.STONE.defaultBlockState());
        assertTrue(support.confirmed(0, 61, 0, deck));
    }

    @Test
    void limitsReadsOnATallUnconfirmedColumn() {
        var reads = new int[1];
        var support = new MinecraftScaffoldSupport(pos -> {
            reads[0]++;
            return scaffold(0);
        });
        assertFalse(support.confirmed(0, 300, 0, scaffold(0)));
        assertEquals(128, reads[0]);
    }

    @Test
    void dryPlacementComputesVanillaStatesAndRefusesLostAnchorsOrBlockedTargets() {
        var world = new HashMap<BlockPos, BlockState>();
        var support = new MinecraftScaffoldSupport(world::get);
        var family = (ScaffoldingBlock) Blocks.SCAFFOLDING;
        var origin = new BlockPos(0, 60, 0);
        var air = Blocks.AIR.defaultBlockState();
        world.put(origin.below(), Blocks.STONE.defaultBlockState());
        world.put(origin, air);
        var anchor = support.dryPlacement(0, 60, 0, family);
        assertNotNull(anchor);
        assertEquals(0, anchor.getValue(ScaffoldingBlock.DISTANCE));
        assertFalse(anchor.getValue(ScaffoldingBlock.BOTTOM));
        world.put(origin, anchor);
        for (int x = 1; x <= 6; x++) {
            var tile = new BlockPos(x, 60, 0);
            world.put(tile, air);
            world.put(tile.below(), air);
            var deck = support.dryPlacement(x, 60, 0, family);
            assertNotNull(deck);
            assertEquals(x, deck.getValue(ScaffoldingBlock.DISTANCE));
            assertTrue(deck.getValue(ScaffoldingBlock.BOTTOM));
            world.put(tile, deck);
        }
        world.put(new BlockPos(7, 60, 0), air);
        world.put(new BlockPos(7, 59, 0), air);
        assertNull(support.dryPlacement(7, 60, 0, family));
        var top = new BlockPos(6, 61, 0);
        world.put(top, air);
        var upstairs = support.dryPlacement(6, 61, 0, family);
        assertNotNull(upstairs);
        assertEquals(6, upstairs.getValue(ScaffoldingBlock.DISTANCE));
        assertFalse(upstairs.getValue(ScaffoldingBlock.BOTTOM));
        world.put(top, Blocks.WATER.defaultBlockState());
        assertNull(support.dryPlacement(6, 61, 0, family));
        world.put(top, air);
        world.put(origin.below(), air);
        assertNull(support.dryPlacement(6, 61, 0, family));
        assertEquals(air, world.get(top), "planning must not change the snapshot");
    }

    private static BlockState scaffold(int distance) {
        return Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, distance);
    }
}
