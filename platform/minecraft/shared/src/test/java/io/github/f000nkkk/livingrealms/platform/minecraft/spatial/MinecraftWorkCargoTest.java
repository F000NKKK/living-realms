package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftWorkCargoTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // Bootstrap initializes registries, but not the runtime item-component bindings.
    private static ItemStack stack(Item item, int count) {
        return stack(item, count, 64);
    }

    private static ItemStack stack(Item item, int count, int maxStackSize) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, maxStackSize).build()), count);
    }

    @Test
    void depositKeepsTheRemainderWhenTheDestinationCapsAStack() {
        var stock = new SimpleContainer(2) {
            @Override
            public int getMaxStackSize() { return 2; }

            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) { return slot == 1; }
        };
        var carrier = new SimpleContainer(stack(Items.WHEAT, 5));
        int moved = MinecraftWorkCargo.deposit(carrier, stock);
        assertEquals(5, stock.getItem(1).getCount() + carrier.getItem(0).getCount());
        assertEquals(2, moved);
        assertTrue(stock.getItem(0).isEmpty());
        assertEquals(2, stock.getItem(1).getCount());
        assertTrue(stock.getItem(1).is(Items.WHEAT));
        assertEquals(3, carrier.getItem(0).getCount());
        assertTrue(carrier.getItem(0).is(Items.WHEAT));
        assertEquals(0, MinecraftWorkCargo.deposit(carrier, stock));
        assertEquals(5, stock.getItem(1).getCount() + carrier.getItem(0).getCount());
    }

    @Test
    void depositHonorsTheLimitWhenMergingWithoutLosingComponents() {
        var stock = new SimpleContainer(2) {
            @Override
            public int getMaxStackSize(ItemStack stack) { return 2; }
        };
        var cargo = stack(Items.WHEAT, 5);
        cargo.set(DataComponents.CUSTOM_NAME, Component.literal("Reserved recipe result"));
        stock.setItem(0, cargo.copyWithCount(1));
        var carrier = new SimpleContainer(cargo);
        assertEquals(3, MinecraftWorkCargo.deposit(carrier, stock));
        assertEquals(2, stock.getItem(0).getCount());
        assertEquals(2, stock.getItem(1).getCount());
        assertEquals(2, carrier.getItem(0).getCount());
        for (var candidate : new ItemStack[]{ stock.getItem(0), stock.getItem(1), carrier.getItem(0) }) {
            assertTrue(ItemStack.isSameItemSameComponents(cargo, candidate));
        }
    }

    @Test
    void roomUsesOnlyRealCapacityInMatchingOrdinaryStacks() {
        var stock = new SimpleContainer(1);
        stock.setItem(0, stack(Items.OAK_LOG, 59));

        assertTrue(MinecraftWorkCargo.room(stock, stack(Items.OAK_LOG, 5)));
        stock.setItem(0, stack(Items.OAK_LOG, 60));
        assertFalse(MinecraftWorkCargo.room(stock, stack(Items.OAK_LOG, 5)));

        stock.setItem(0, stack(Items.COBBLESTONE, 64));
        assertFalse(MinecraftWorkCargo.room(stock, stack(Items.OAK_LOG, 5)));
    }

    @Test
    void legacyRecoveryRemainsNarrowerThanRecipeOutputAdmission() {
        var stock = new SimpleContainer(1);

        assertTrue(MinecraftWorkCargo.room(stock, stack(Items.OAK_LOG, 5)));
        assertFalse(MinecraftWorkCargo.room(stock, stack(Items.STONE, 1)));
        assertFalse(MinecraftWorkCargo.recoverable(stack(Items.DIAMOND, 64)));
        assertFalse(MinecraftWorkCargo.recoverable(stack(Items.COPPER_INGOT, 3)));
        assertTrue(MinecraftWorkCargo.recipeOutputRoom(stock, stack(Items.STONE, 1)));
        assertTrue(MinecraftWorkCargo.recipeOutputRoom(stock, stack(Items.DIAMOND, 64)));
        assertTrue(MinecraftWorkCargo.recipeOutputRoom(stock, stack(Items.COPPER_INGOT, 3)));
        assertFalse(MinecraftWorkCargo.recoverable(stack(Items.DIAMOND, 65)));
        assertFalse(MinecraftWorkCargo.recoverable(stack(Items.IRON_PICKAXE, 2, 1)));
        assertFalse(MinecraftWorkCargo.room(stock, ItemStack.EMPTY));

        var named = stack(Items.OAK_LOG, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("not ordinary stock"));
        assertFalse(MinecraftWorkCargo.room(stock, named));
        assertTrue(MinecraftWorkCargo.recipeOutputRoom(stock, named));
    }

    @Test
    void roomHonorsSlotInsertionRulesAndContainerStackLimit() {
        var restricted = new SimpleContainer(1) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return false;
            }
        };
        assertFalse(MinecraftWorkCargo.room(restricted, stack(Items.OAK_LOG, 1)));

        var limited = new SimpleContainer(1) {
            @Override
            public int getMaxStackSize() {
                return 2;
            }
        };
        assertFalse(MinecraftWorkCargo.room(limited, stack(Items.OAK_LOG, 3)));
        var twoSlots = new SimpleContainer(2) {
            @Override
            public int getMaxStackSize() {
                return 2;
            }
        };
        assertTrue(MinecraftWorkCargo.room(twoSlots, stack(Items.OAK_LOG, 3)));
    }

    @Test
    void ironIngotsUseTheSameBoundedOrdinaryCargoPolicyAsRawIron() {
        var rawIron = stack(Items.RAW_IRON, 2);
        var ingots = stack(Items.IRON_INGOT, 3);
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
        assertTrue(MinecraftWorkCargo.recipeOutput(stack(Items.GOLD_INGOT, 2)));
        assertTrue(MinecraftWorkCargo.recipeOutput(stack(Items.DIAMOND, 1)));
        assertTrue(MinecraftWorkCargo.recipeOutput(stack(Items.IRON_INGOT, 64)));
        assertFalse(MinecraftWorkCargo.recipeOutput(stack(Items.IRON_INGOT, 65)));

        var named = stack(Items.IRON_INGOT, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("bound output"));
        assertTrue(MinecraftWorkCargo.recipeOutput(named));
        assertFalse(MinecraftWorkCargo.recipeOutput(stack(Items.IRON_INGOT, 65)));
        assertFalse(MinecraftWorkCargo.recipeOutput(ItemStack.EMPTY));
    }

    @Test
    void recipeOutputPickupPreservesComponentsAndNeverDuplicatesStock() {
        var named = stack(Items.DIAMOND, 3);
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
        var named = stack(Items.IRON_INGOT, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("crafted ingot"));
        assertTrue(MinecraftWorkCargo.recipeOutput(named));
        assertTrue(MinecraftWorkCargo.recipeOutputRoom(new SimpleContainer(1), named));

        var different = stack(Items.IRON_INGOT, 64);
        different.set(DataComponents.CUSTOM_NAME, Component.literal("other ingot"));
        assertFalse(MinecraftWorkCargo.recipeOutputRoom(new SimpleContainer(different), named));
        assertFalse(MinecraftWorkCargo.recipeOutputRoom(null, named));
    }

    @Test
    void unavailableStorageNeverClaimsCapacity() {
        assertFalse(MinecraftWorkCargo.room(null, stack(Items.OAK_LOG, 1)));
    }
    @Test
    void recipePickupLeavesStockAloneWhenCarrierCannotFitTheWholeStack() {
        var named = stack(Items.DIAMOND, 3);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("crafted output"));
        var stock = new SimpleContainer(named);
        var carrier = new SimpleContainer(1) {
            @Override
            public int getMaxStackSize() { return 1; }
        };
        var expected = named.copy();
        boolean moved = MinecraftWorkCargo.pickupRecipeOutput(stock, 0, expected, 2, carrier);
        assertAll(
                () -> assertFalse(moved),
                () -> assertTrue(ItemStack.matches(expected, stock.getItem(0))),
                () -> assertTrue(carrier.getItem(0).isEmpty()),
                () -> assertEquals(3, stock.getItem(0).getCount() + carrier.getItem(0).getCount()));
        assertTrue(MinecraftWorkCargo.pickupRecipeOutput(stock, 0, named.copy(), 1, carrier));
        assertEquals(2, stock.getItem(0).getCount());
        assertTrue(ItemStack.matches(named.copyWithCount(1), carrier.getItem(0)));
    }

    @Test
    void bothPickupPoliciesRespectCarrierSlotAdmissionBeforeDebitingStock() {
        var logs = stack(Items.OAK_LOG, 3);
        var stock = new SimpleContainer(logs);
        var rejected = new SimpleContainer(1) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
        };
        assertFalse(MinecraftWorkCargo.pickup(stock, 0, null, 1, new SimpleContainer(1)));
        assertFalse(MinecraftWorkCargo.pickupRecipeOutput(stock, 0, null, 1, new SimpleContainer(1)));
        assertFalse(MinecraftWorkCargo.pickup(stock, 0, logs.copy(), 1, rejected));
        assertFalse(MinecraftWorkCargo.pickupRecipeOutput(stock, 0, logs.copy(), 1, rejected));
        assertTrue(ItemStack.matches(logs, stock.getItem(0)));
        assertTrue(rejected.getItem(0).isEmpty());
    }
}
