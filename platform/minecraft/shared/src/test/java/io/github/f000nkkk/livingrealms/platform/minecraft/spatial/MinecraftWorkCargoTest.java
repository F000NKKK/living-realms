package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftWorkCargoTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void roomUsesOnlyRealCapacityInMatchingOrdinaryStacks() {
        var stock = new SimpleContainer(1);
        stock.setItem(0, new ItemStack(Items.OAK_LOG, 59));

        assertTrue(MinecraftWorkCargo.room(stock, new ItemStack(Items.OAK_LOG, 5)));
        stock.setItem(0, new ItemStack(Items.OAK_LOG, 60));
        assertFalse(MinecraftWorkCargo.room(stock, new ItemStack(Items.OAK_LOG, 5)));

        stock.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        assertFalse(MinecraftWorkCargo.room(stock, new ItemStack(Items.OAK_LOG, 5)));
    }

    @Test
    void roomAcceptsAnEmptySlotButRejectsUnsupportedOrModifiedCargo() {
        var stock = new SimpleContainer(1);

        assertTrue(MinecraftWorkCargo.room(stock, new ItemStack(Items.OAK_LOG, 5)));
        assertFalse(MinecraftWorkCargo.room(stock, new ItemStack(Items.STONE, 1)));
        assertFalse(MinecraftWorkCargo.room(stock, ItemStack.EMPTY));

        var named = new ItemStack(Items.OAK_LOG, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("not ordinary stock"));
        assertFalse(MinecraftWorkCargo.room(stock, named));
    }

    @Test
    void unavailableStorageNeverClaimsCapacity() {
        assertFalse(MinecraftWorkCargo.room(null, new ItemStack(Items.OAK_LOG, 1)));
    }
}
