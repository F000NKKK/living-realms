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

final class MinecraftFarmCargoTest {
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
    void admitsOnlyOrdinaryCropsAndEnoughStorageSpace() {
        assertFalse(MinecraftFarmCargo.ordinary(ItemStack.EMPTY));
        assertFalse(MinecraftFarmCargo.ordinary(stack(Items.OAK_LOG, 1)));
        assertFalse(MinecraftFarmCargo.room(null, stack(Items.WHEAT, 1)));
        var stock = new SimpleContainer(stack(Items.WHEAT, 63), stack(Items.WHEAT_SEEDS, 64));
        assertTrue(MinecraftFarmCargo.room(stock, stack(Items.WHEAT, 1)));
        assertFalse(MinecraftFarmCargo.room(stock, stack(Items.WHEAT, 2)));
        assertFalse(MinecraftFarmCargo.room(stock, stack(Items.WHEAT_SEEDS, 1)));
        stock.setItem(1, ItemStack.EMPTY);
        assertTrue(MinecraftFarmCargo.room(stock, stack(Items.WHEAT_SEEDS, 3)));
        assertEquals(63, stock.getItem(0).getCount());
        assertTrue(stock.getItem(1).isEmpty());
    }

    @Test
    void transfersActualCargoWithoutInventingOrDeletingRemainder() {
        var carrier = new SimpleContainer(stack(Items.WHEAT_SEEDS, 5));
        var stock = new SimpleContainer(ItemStack.EMPTY);
        assertTrue(MinecraftFarmCargo.room(stock, carrier.getItem(0)));
        assertEquals(5, MinecraftWorkCargo.deposit(carrier, stock));
        assertTrue(carrier.getItem(0).isEmpty());
        assertTrue(stock.getItem(0).is(Items.WHEAT_SEEDS));
        assertEquals(5, stock.getItem(0).getCount());
    }
}
