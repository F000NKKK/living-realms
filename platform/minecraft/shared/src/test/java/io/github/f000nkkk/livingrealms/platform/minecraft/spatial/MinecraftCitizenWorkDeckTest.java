package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.BLOCKED;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.CANDIDATE;
import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftCitizenSpawnProbe.Usage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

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
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(wet, air, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(collapsing, air, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(deck, deck, air, WORK_DECK));
        assertEquals(BLOCKED, MinecraftCitizenSpawnProbe.terrain(deck, air, deck, WORK_DECK));
        assertEquals(CANDIDATE, MinecraftCitizenSpawnProbe.terrain(deck, deck, deck, TRAVEL));
    }
}
