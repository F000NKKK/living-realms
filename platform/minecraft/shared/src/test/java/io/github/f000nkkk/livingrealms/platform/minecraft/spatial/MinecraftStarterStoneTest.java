package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftStarterStoneTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count) {
        var components = DataComponentMap.builder().set(
                DataComponents.MAX_STACK_SIZE, item == Items.WOODEN_PICKAXE ? 1 : 64);
        if (item == Items.WOODEN_PICKAXE) {
            components.set(DataComponents.MAX_DAMAGE, 59).set(DataComponents.DAMAGE, 0);
        }
        return new ItemStack(Holder.direct(item, components.build()), count);
    }

    @Test
    void canUseAWornPlainPickaxeButNotANamedOrStaleStack() {
        var plain = stack(Items.WOODEN_PICKAXE, 1);
        var worn = plain.copy();
        worn.setDamageValue(7);
        var named = plain.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Kept for its owner"));
        var stock = new SimpleContainer(named, worn, stack(Items.COBBLESTONE, 63));
        var slot = MinecraftStarterStone.reserve(stock, plain).toOptional().orElseThrow();
        assertEquals(1, slot.index());
        assertEquals(7, slot.expected().getDamageValue());
        assertTrue(MinecraftStarterStone.current(stock, slot));
        stock.getItem(1).setDamageValue(8);
        assertFalse(MinecraftStarterStone.current(stock, slot));
        stock.setItem(1, ItemStack.EMPTY);
        assertTrue(MinecraftStarterStone.reserve(stock, plain).isNone());
    }

    @Test
    void requiresActualStorageRoomAndDoesNotMutateStockAtAdmission() {
        var plain = stack(Items.WOODEN_PICKAXE, 1);
        var stock = new SimpleContainer(plain, stack(Items.COBBLESTONE, 64));
        assertTrue(MinecraftStarterStone.reserve(stock, plain).isNone());
        stock.getItem(1).shrink(1);
        assertTrue(MinecraftStarterStone.reserve(stock, plain).isSome());
        assertEquals(63, stock.getItem(1).getCount());
        assertEquals(0, plain.getDamageValue());
    }
}
