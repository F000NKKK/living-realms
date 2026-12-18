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
    void roomAcceptsAnyOrdinaryRecipeCargoButRejectsModifiedCargo() {
        var stock = new SimpleContainer(1);

        assertTrue(MinecraftWorkCargo.room(stock, new ItemStack(Items.OAK_LOG, 5)));
        assertTrue(MinecraftWorkCargo.room(stock, new ItemStack(Items.STONE, 1)));
        assertTrue(MinecraftWorkCargo.recoverable(new ItemStack(Items.DIAMOND, 64)));
        assertTrue(MinecraftWorkCargo.recoverable(new ItemStack(Items.COPPER_INGOT, 3)));
        assertFalse(MinecraftWorkCargo.recoverable(new ItemStack(Items.DIAMOND, 65)));
        assertFalse(MinecraftWorkCargo.recoverable(new ItemStack(Items.IRON_PICKAXE, 2)));
        assertFalse(MinecraftWorkCargo.room(stock, ItemStack.EMPTY));

        var named = new ItemStack(Items.OAK_LOG, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("not ordinary stock"));
        assertFalse(MinecraftWorkCargo.room(stock, named));
    }

    @Test
    void roomHonorsSlotInsertionRulesAndContainerStackLimit() {
        var restricted = new SimpleContainer(1) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return false;
            }
        };
        assertFalse(MinecraftWorkCargo.room(restricted, new ItemStack(Items.OAK_LOG, 1)));

        var limited = new SimpleContainer(1) {
            @Override
            public int getMaxStackSize() {
                return 2;
            }
        };
        assertFalse(MinecraftWorkCargo.room(limited, new ItemStack(Items.OAK_LOG, 3)));
        var twoSlots = new SimpleContainer(2) {
            @Override
            public int getMaxStackSize() {
                return 2;
            }
        };
        assertTrue(MinecraftWorkCargo.room(twoSlots, new ItemStack(Items.OAK_LOG, 3)));
    }

    @Test
    void ironIngotsUseTheSameBoundedOrdinaryCargoPolicyAsRawIron() {
        var rawIron = new ItemStack(Items.RAW_IRON, 2);
        var ingots = new ItemStack(Items.IRON_INGOT, 3);
        assertTrue(MinecraftWorkCargo.recoverable(rawIron));
        assertTrue(MinecraftWorkCargo.recoverable(ingots));
        assertTrue(MinecraftWorkCargo.room(new SimpleContainer(1), ingots));
        ingots.setCount(6);
        assertFalse(MinecraftWorkCargo.recoverable(ingots));
        ingots.setCount(3);
        ingots.set(DataComponents.CUSTOM_NAME, Component.literal("personal ingots"));
        assertFalse(MinecraftWorkCargo.recoverable(ingots));
    }

    @Test
    void ordinaryRecipeProductsAcceptTheirFullNativeStackLimitButRejectOverflow() {
        assertTrue(MinecraftWorkCargo.recipeOutput(new ItemStack(Items.GOLD_INGOT, 2)));
        assertTrue(MinecraftWorkCargo.recipeOutput(new ItemStack(Items.DIAMOND, 1)));
        assertTrue(MinecraftWorkCargo.recipeOutput(new ItemStack(Items.IRON_INGOT, 64)));
        assertFalse(MinecraftWorkCargo.recipeOutput(new ItemStack(Items.IRON_INGOT, 65)));

        var named = new ItemStack(Items.IRON_INGOT, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("bound output"));
        assertTrue(MinecraftWorkCargo.recipeOutput(named));
        assertFalse(MinecraftWorkCargo.recipeOutput(new ItemStack(Items.IRON_INGOT, 65)));
        assertFalse(MinecraftWorkCargo.recipeOutput(ItemStack.EMPTY));
    }

    @Test
    void recipeOutputPickupPreservesComponentsAndNeverDuplicatesStock() {
        var named = new ItemStack(Items.DIAMOND, 3);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("crafted diamond"));
        var stock = new SimpleContainer(named);
        var carrier = new SimpleContainer(1);

        assertTrue(MinecraftWorkCargo.pickupRecipeOutput(stock, 0, named.copy(), 2, carrier));
        assertEquals(1, stock.getItem(0).getCount());
        assertEquals(2, carrier.getItem(0).getCount());
        assertEquals(Component.literal("crafted diamond"),
                carrier.getItem(0).get(DataComponents.CUSTOM_NAME));
        assertFalse(MinecraftWorkCargo.pickupRecipeOutput(stock, 0, named, 2, new SimpleContainer(1)));
        assertEquals(1, stock.getItem(0).getCount());
    }

    @Test
    void recipeOutputStoragePreservesExactComponentsAndUsesNativeCapacity() {
        var named = new ItemStack(Items.IRON_INGOT, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("crafted ingot"));
        assertTrue(MinecraftWorkCargo.recipeOutput(named));
        assertTrue(MinecraftWorkCargo.recipeOutputRoom(new SimpleContainer(1), named));

        var different = new ItemStack(Items.IRON_INGOT, 64);
        different.set(DataComponents.CUSTOM_NAME, Component.literal("other ingot"));
        assertFalse(MinecraftWorkCargo.recipeOutputRoom(new SimpleContainer(different), named));
        assertFalse(MinecraftWorkCargo.recipeOutputRoom(null, named));
    }

    @Test
    void unavailableStorageNeverClaimsCapacity() {
        assertFalse(MinecraftWorkCargo.room(null, new ItemStack(Items.OAK_LOG, 1)));
    }
}
