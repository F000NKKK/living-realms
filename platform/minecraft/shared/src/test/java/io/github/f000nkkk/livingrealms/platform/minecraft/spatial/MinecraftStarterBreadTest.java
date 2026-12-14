package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftStarterBreadTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @Test
    void consumesThreeWheatAndStoresExactlyOneBreadInFreedSlot() {
        var stock = new SimpleContainer(stack(Items.WHEAT, 1), stack(Items.WHEAT, 2),
                stack(Items.WHEAT_SEEDS, 64));
        var plan = MinecraftStarterBread.plan(stock, stack(Items.BREAD, 1)).orElseThrow();
        assertEquals(2, plan.slots().size());
        assertTrue(plan.slots().getFirst().after().is(Items.BREAD));
        assertEquals(1, plan.slots().getFirst().after().getCount());
        assertTrue(plan.slots().getLast().after().isEmpty());
        assertEquals(1, stock.getItem(0).getCount());
        assertEquals(2, stock.getItem(1).getCount());
        assertEquals(64, stock.getItem(2).getCount());
        assertTrue(MinecraftStarterBread.current(stock, plan));
        stock.getItem(1).shrink(1);
        assertFalse(MinecraftStarterBread.current(stock, plan));
    }

    @Test
    void refusesMissingIngredientsFullOutputAndWrongRecipeResult() {
        var shortage = new SimpleContainer(stack(Items.WHEAT, 2), ItemStack.EMPTY);
        assertTrue(MinecraftStarterBread.plan(shortage, stack(Items.BREAD, 1)).isEmpty());
        var full = new SimpleContainer(stack(Items.WHEAT, 4), stack(Items.WHEAT_SEEDS, 64));
        assertTrue(MinecraftStarterBread.plan(full, stack(Items.BREAD, 1)).isEmpty());
        assertTrue(MinecraftStarterBread.plan(full, stack(Items.BREAD, 2)).isEmpty());
        assertTrue(MinecraftStarterBread.plan(full, stack(Items.WHEAT, 1)).isEmpty());
        assertEquals(4, full.getItem(0).getCount());
    }

    @Test
    void mergesIntoExistingBreadStack() {
        var stock = new SimpleContainer(stack(Items.WHEAT, 8), stack(Items.BREAD, 63));
        var plan = MinecraftStarterBread.plan(stock, stack(Items.BREAD, 1)).orElseThrow();
        assertEquals(5, plan.slots().getFirst().after().getCount());
        assertEquals(64, plan.slots().getLast().after().getCount());
        assertEquals(8, stock.getItem(0).getCount());
        assertEquals(63, stock.getItem(1).getCount());
    }

    @Test
    void pickupRemovesOnlyWheatAndRejectsChangedStock() {
        var stock = new SimpleContainer(stack(Items.WHEAT, 1), stack(Items.WHEAT, 2),
                stack(Items.WHEAT_SEEDS, 64));
        var output = stack(Items.BREAD, 1);
        var plan = MinecraftStarterBread.plan(stock, output).orElseThrow();
        var pickup = MinecraftStarterBread.pickupSlots(stock, plan, output).orElseThrow();
        assertTrue(pickup.get(0).isEmpty());
        assertTrue(pickup.get(1).isEmpty());
        assertEquals(64, pickup.get(2).getCount());
        assertEquals(1, stock.getItem(0).getCount());
        assertEquals(2, stock.getItem(1).getCount());
        stock.getItem(1).shrink(1);
        assertTrue(MinecraftStarterBread.pickupSlots(stock, plan, output).isEmpty());
    }

    @Test
    void physicalCargoCraftsOnceAndWaitsForRoomBeforeDelivery() {
        var cargo = new SimpleContainer(stack(Items.WHEAT, 3));
        var output = stack(Items.BREAD, 1);
        assertFalse(MinecraftStarterBread.craftCargo(cargo, stack(Items.BREAD, 2)));
        assertTrue(MinecraftStarterBread.ingredients(cargo));
        assertTrue(MinecraftStarterBread.craftCargo(cargo, output));
        assertTrue(MinecraftStarterBread.product(cargo));
        assertFalse(MinecraftStarterBread.craftCargo(cargo, output));
        assertTrue(MinecraftWorkCargo.food(cargo.getItem(0)));
        assertTrue(MinecraftWorkCargo.recoverable(cargo.getItem(0)));
        assertFalse(MinecraftWorkCargo.recoverable(stack(Items.BREAD, 2)));
        var stock = new SimpleContainer(stack(Items.WHEAT_SEEDS, 64));
        assertFalse(MinecraftStarterBread.deliver(stock, cargo));
        assertTrue(MinecraftStarterBread.product(cargo));
        stock.setItem(0, ItemStack.EMPTY);
        assertTrue(MinecraftStarterBread.deliver(stock, cargo));
        assertTrue(cargo.getItem(0).isEmpty());
        assertEquals(1, stock.getItem(0).getCount());
        assertTrue(stock.getItem(0).is(Items.BREAD));
        assertFalse(MinecraftStarterBread.deliver(stock, cargo));
    }

    @Test
    void reserveStopsAtSelectedTargetAndResumesAfterRealConsumption() {
        var stock = new SimpleContainer(stack(Items.BREAD, 10), stack(Items.BREAD, 6),
                stack(Items.WHEAT, 64));
        assertEquals(16, MinecraftStarterBread.stockCount(stock));
        assertFalse(MinecraftStarterBread.needsRestock(stock, 16));
        assertTrue(MinecraftStarterBread.needsRestock(stock, 32));
        assertTrue(MinecraftStarterBread.needsRestock(stock, 64));
        assertFalse(MinecraftStarterBread.needsRestock(stock, 17));
        assertFalse(MinecraftStarterBread.needsRestock(null, 16));
        stock.getItem(1).shrink(1);
        assertEquals(15, MinecraftStarterBread.stockCount(stock));
        assertTrue(MinecraftStarterBread.needsRestock(stock, 16));
        assertEquals(64, stock.getItem(2).getCount());
    }
}
