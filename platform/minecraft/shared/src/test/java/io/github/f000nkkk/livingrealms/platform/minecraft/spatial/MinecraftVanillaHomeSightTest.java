package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftVanillaHomeSightTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void checksVanillaShapesAndNeverTreatsUnknownTerrainAsAir() {
        var stance = new BlockPoint(0, 0, 0);
        var target = new BlockPoint(3, 0, 0);
        var between = new BlockPos(1, 1, 0);
        assertTrue(MinecraftVanillaHomeSight.visible(stance, target, 1.7, -8, 24,
                ignored -> Blocks.AIR.defaultBlockState()));
        assertFalse(MinecraftVanillaHomeSight.visible(stance, target, 1.7, -8, 24,
                at -> at.equals(between) ? Blocks.BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState()));
        assertFalse(MinecraftVanillaHomeSight.visible(stance, target, 1.7, -8, 24,
                at -> at.equals(between) ? null : Blocks.AIR.defaultBlockState()));
    }
}
