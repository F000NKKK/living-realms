package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Cell;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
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
        var work = new MinecraftStarterReplant.Site(root, new BlockPoint(2, 1, 1));
        assertTrue(MinecraftStarterReplant.site(work, grove, p -> p.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
        assertFalse(MinecraftStarterReplant.site(work, grove, p -> p.equals(root) ? Cell.SOLID : Cell.ROOT_SOIL));
        assertFalse(MinecraftStarterReplant.site(work, grove, p -> p.equals(root) ? Cell.AIR : Cell.UNAVAILABLE));
        assertFalse(MinecraftStarterReplant.site(work, grove, p -> Cell.AIR));
        var wrongStance = new MinecraftStarterReplant.Site(root, new BlockPoint(2, 2, 1));
        assertFalse(MinecraftStarterReplant.site(wrongStance, grove, p -> p.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
    }

    @Test
    void liveSurveyRejectsRegrownTreeExistingSaplingAndNearbyObstruction() {
        var grove = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 6, 2));
        var root = new BlockPoint(1, 1, 1);
        var soil = new BlockPoint(1, 0, 1);
        var adjacent = new BlockPoint(2, 1, 1);
        for (var changed : new Cell[]{Cell.OAK_TRUNK, Cell.BLOCKED, Cell.UNAVAILABLE}) {
            assertFalse(MinecraftStarterReplant.rootAvailable(root, grove,
                    point -> point.equals(root) ? changed : point.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
            assertFalse(MinecraftStarterReplant.rootAvailable(root, grove,
                    point -> point.equals(adjacent) ? changed : point.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
        }
        assertFalse(MinecraftStarterReplant.rootAvailable(root, grove,
                point -> point.equals(new BlockPoint(1, 2, 1)) ? Cell.SOLID
                        : point.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
        assertTrue(MinecraftStarterReplant.rootAvailable(root, grove,
                point -> point.equals(soil) ? Cell.ROOT_SOIL : Cell.AIR));
    }

    private static ItemStack saplings(int count) {
        return new ItemStack(Holder.direct(Items.OAK_SAPLING, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @Test
    void saplingMovesExactlyOnceAndRemainsRecoverable() {
        var stock = new SimpleContainer(saplings(3));
        var cargo = new SimpleContainer(1);
        var seed = MinecraftStarterReplant.reserve(stock).orElseThrow();
        assertTrue(MinecraftStarterReplant.pickup(stock, seed, cargo));
        assertEquals(2, stock.getItem(0).getCount());
        assertTrue(MinecraftStarterReplant.carried(cargo));
        assertTrue(MinecraftWorkCargo.recoverable(cargo.getItem(0)));
        assertFalse(MinecraftStarterReplant.pickup(stock, seed, new SimpleContainer(1)));
        assertFalse(MinecraftStarterReplant.pickup(stock, MinecraftStarterReplant.reserve(stock).orElseThrow(), cargo));
        assertFalse(MinecraftWorkCargo.recoverable(saplings(2)));
        assertTrue(MinecraftStarterReplant.reserve(new SimpleContainer(1)).isEmpty());
    }
}
