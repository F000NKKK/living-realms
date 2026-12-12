package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftShelterPlacementProbe.TargetClearance.*;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftShelterClearanceTest {
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void keepsTheCorrectBlockAndRefusesContainersFluidAndUnbreakableBlocks() {
        assertEquals(MATCHES, MinecraftShelterPlacementProbe.classifyClearance(Blocks.COBBLESTONE.defaultBlockState(), COBBLE));
        assertEquals(CLEAR, MinecraftShelterPlacementProbe.classifyClearance(Blocks.AIR.defaultBlockState(), COBBLE));
        assertEquals(CANDIDATE, MinecraftShelterPlacementProbe.classifyClearance(Blocks.STONE.defaultBlockState(), COBBLE));
        for (var forbidden : List.of(Blocks.CHEST, Blocks.BARREL, Blocks.BEDROCK, Blocks.WATER, Blocks.SCAFFOLDING)) {
            assertEquals(REFUSED, MinecraftShelterPlacementProbe.classifyClearance(forbidden.defaultBlockState(), COBBLE));
        }
    }

    @Test
    void distinguishesStorageThatBlocksTheExactPlannedBlockFromOtherTerrain() {
        for (var storage : List.of(Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL, Blocks.FURNACE,
                Blocks.BLAST_FURNACE, Blocks.SMOKER)) {
            assertTrue(MinecraftShelterPlacementProbe.isBlockingStorage(storage.defaultBlockState(), COBBLE));
            assertEquals(REFUSED, MinecraftShelterPlacementProbe.classifyClearance(storage.defaultBlockState(), COBBLE));
        }
        assertFalse(MinecraftShelterPlacementProbe.isBlockingStorage(Blocks.CHEST.defaultBlockState(),
                new NamespacedId("minecraft", "chest")));
        assertTrue(MinecraftShelterPlacementProbe.isBlockingStorage(Blocks.CHEST.defaultBlockState(),
                new NamespacedId("another", "chest")));
        assertFalse(MinecraftShelterPlacementProbe.isBlockingStorage(Blocks.STONE.defaultBlockState(), COBBLE));
        assertFalse(MinecraftShelterPlacementProbe.isBlockingStorage(Blocks.AIR.defaultBlockState(), COBBLE));
    }

    @Test
    void neverRemovesTheFootingOfAnyStepInTheEscapePath() {
        var obstruction = new BlockPoint(3, 10, 4);
        var start = new BlockPoint(2, 11, 4);
        var crossing = new BlockPoint(3, 11, 4);
        var alternative = new BlockPoint(3, 11, 5);
        assertFalse(MinecraftShelterPlacementProbe.pathKeepsFooting(obstruction, List.of()));
        assertFalse(MinecraftShelterPlacementProbe.pathKeepsFooting(obstruction, List.of(start, crossing, alternative)));
        assertTrue(MinecraftShelterPlacementProbe.pathKeepsFooting(obstruction, List.of(start, alternative)));
    }
}
