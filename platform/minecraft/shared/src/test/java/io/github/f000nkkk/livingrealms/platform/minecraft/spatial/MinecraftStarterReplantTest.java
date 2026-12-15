package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Cell;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftStarterReplantTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void exactRootMustRemainEmptyAndSupported() {
        var grove = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 6, 2));
        var root = new BlockPoint(1, 1, 1);
        var soil = new BlockPoint(1, 0, 1);
        var work = new StarterWoodSearch.Work(root, 4, new BlockPoint(2, 1, 1), new BlockPoint(5, 1, 1));
        assertTrue(MinecraftStarterReplant.site(work, grove, p -> p.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
        assertFalse(MinecraftStarterReplant.site(work, grove, p -> p.equals(root) ? Cell.SOLID : Cell.ROOT_SOIL));
        assertFalse(MinecraftStarterReplant.site(work, grove, p -> p.equals(root) ? Cell.AIR : Cell.UNAVAILABLE));
        assertFalse(MinecraftStarterReplant.site(work, grove, p -> Cell.AIR));
        var wrongStance = new StarterWoodSearch.Work(root, 4, new BlockPoint(2, 2, 1), work.stock());
        assertFalse(MinecraftStarterReplant.site(wrongStance, grove, p -> p.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
    }

    @Test
    void saplingMovesExactlyOnceAndRemainsRecoverable() {
        var stock = new SimpleContainer(new ItemStack(Items.OAK_SAPLING, 3));
        var cargo = new SimpleContainer(1);
        var seed = MinecraftStarterReplant.reserve(stock).orElseThrow();
        assertTrue(MinecraftStarterReplant.pickup(stock, seed, cargo));
        assertEquals(2, stock.getItem(0).getCount());
        assertTrue(MinecraftStarterReplant.carried(cargo));
        assertTrue(MinecraftWorkCargo.recoverable(cargo.getItem(0)));
        assertFalse(MinecraftStarterReplant.pickup(stock, seed, new SimpleContainer(1)));
        assertFalse(MinecraftStarterReplant.pickup(stock, MinecraftStarterReplant.reserve(stock).orElseThrow(), cargo));
        assertFalse(MinecraftWorkCargo.recoverable(new ItemStack(Items.OAK_SAPLING, 2)));
        assertTrue(MinecraftStarterReplant.reserve(new SimpleContainer(1)).isEmpty());
    }
}
