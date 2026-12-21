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

    @Test
    void allSupportedCropProductsUseTheSameCargoAndStorageRules() {
        for (var item : new Item[]{Items.WHEAT, Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO,
                Items.POISONOUS_POTATO, Items.BEETROOT, Items.BEETROOT_SEEDS, Items.PUMPKIN, Items.PUMPKIN_SEEDS,
                Items.MELON_SLICE, Items.MELON_SEEDS, Items.SUGAR_CANE}) {
            var carrier = new SimpleContainer(stack(item, 3));
            var stock = new SimpleContainer(stack(item, 61));
            assertTrue(MinecraftFarmCargo.ordinary(carrier.getItem(0)));
            assertTrue(MinecraftFarmCargo.room(stock, carrier.getItem(0)));
            assertEquals(3, MinecraftWorkCargo.deposit(carrier, stock));
            assertTrue(carrier.getItem(0).isEmpty());
            assertEquals(64, stock.getItem(0).getCount());
        }
    }

    @Test
    void nativeCropCatalogPreservesEachPlantingMaterial() {
        var crops = io.github.f000nkkk.livingrealms.core.settlement.StarterFarm.Crop.values();
        var seeds = new Item[]{Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.BEETROOT_SEEDS,
                Items.PUMPKIN_SEEDS, Items.MELON_SEEDS, Items.SUGAR_CANE};
        var blocks = new net.minecraft.world.level.block.Block[]{net.minecraft.world.level.block.Blocks.WHEAT,
                net.minecraft.world.level.block.Blocks.CARROTS, net.minecraft.world.level.block.Blocks.POTATOES,
                net.minecraft.world.level.block.Blocks.BEETROOTS, net.minecraft.world.level.block.Blocks.PUMPKIN_STEM,
                net.minecraft.world.level.block.Blocks.MELON_STEM, net.minecraft.world.level.block.Blocks.SUGAR_CANE};
        assertEquals(seeds.length, crops.length);
        for (int i = 0; i < crops.length; i++) {
            assertSame(seeds[i], MinecraftFarmCrops.seed(crops[i]));
            assertSame(blocks[i], MinecraftFarmCrops.block(crops[i]));
            assertTrue(MinecraftFarmCrops.supported(blocks[i]));
        }
        assertTrue(MinecraftFarmCrops.supported(net.minecraft.world.level.block.Blocks.MELON));
        assertFalse(MinecraftFarmCrops.supported(net.minecraft.world.level.block.Blocks.CACTUS));
        assertFalse(MinecraftFarmCrops.cargo(stack(Items.BREAD, 1)));
    }

    @Test
    void plantingReservesOnlyChosenMaterialAndRefusesChangedStack() {
        var crops = io.github.f000nkkk.livingrealms.core.settlement.StarterFarm.Crop.values();
        var stock = new SimpleContainer(stack(Items.WHEAT_SEEDS, 8), stack(Items.CARROT, 4),
                stack(Items.POTATO, 3), stack(Items.BEETROOT_SEEDS, 2), stack(Items.PUMPKIN_SEEDS, 4),
                stack(Items.MELON_SEEDS, 4), stack(Items.SUGAR_CANE, 4), stack(Items.POISONOUS_POTATO, 5));
        for (int i = 0; i < crops.length; i++) {
            var slot = MinecraftStarterSeeding.reserve(stock, crops[i]).orElseThrow();
            assertEquals(i, slot.index());
            assertEquals(crops[i], slot.crop());
            assertTrue(MinecraftStarterSeeding.current(stock, slot));
            stock.getItem(i).shrink(1);
            assertFalse(MinecraftStarterSeeding.current(stock, slot));
        }
        var poisoned = new SimpleContainer(stack(Items.POISONOUS_POTATO, 5));
        assertTrue(MinecraftStarterSeeding.reserve(poisoned, crops[2]).isEmpty());
    }

    @Test
    void exactPickupRejectsStaleStockAndOccupiedCarrierWithoutMutation() {
        var stock = new SimpleContainer(stack(Items.WHEAT_SEEDS, 8), stack(Items.OAK_LOG, 5));
        var cargo = new SimpleContainer(1);
        var expected = stock.getItem(0).copy();
        stock.getItem(0).shrink(1);
        assertFalse(MinecraftWorkCargo.pickup(stock, 0, expected, 1, cargo));
        assertEquals(7, stock.getItem(0).getCount());
        assertTrue(cargo.getItem(0).isEmpty());
        cargo.setItem(0, stack(Items.BREAD, 1));
        assertFalse(MinecraftWorkCargo.pickup(stock, 0, stock.getItem(0).copy(), 1, cargo));
        assertEquals(7, stock.getItem(0).getCount());
        cargo.setItem(0, ItemStack.EMPTY);
        assertFalse(MinecraftWorkCargo.pickup(stock, 0, stock.getItem(0).copy(), 0, cargo));
        assertFalse(MinecraftWorkCargo.pickup(stock, 0, stock.getItem(0).copy(), 8, cargo));
        assertTrue(MinecraftWorkCargo.pickup(stock, 1, stock.getItem(1).copy(), 3, cargo));
        assertEquals(2, stock.getItem(1).getCount());
        assertEquals(3, cargo.getItem(0).getCount());
        assertTrue(cargo.getItem(0).is(Items.OAK_LOG));
    }

    @Test
    void eachSeedIsPhysicallyTakenAndCanBeReturnedAfterInterruption() {
        for (var crop : io.github.f000nkkk.livingrealms.core.settlement.StarterFarm.Crop.values()) {
            var item = MinecraftFarmCrops.seed(crop);
            var stock = new SimpleContainer(stack(item, 2));
            var cargo = new SimpleContainer(1);
            var slot = MinecraftStarterSeeding.reserve(stock, crop).orElseThrow();
            assertTrue(MinecraftStarterSeeding.pickup(stock, slot, cargo));
            assertEquals(1, stock.getItem(0).getCount());
            assertTrue(MinecraftStarterSeeding.carried(cargo, crop));
            assertFalse(MinecraftStarterSeeding.pickup(stock, slot, cargo));
            assertTrue(MinecraftWorkCargo.food(cargo.getItem(0)));
            assertEquals(1, MinecraftWorkCargo.deposit(cargo, stock));
            assertEquals(2, stock.getItem(0).getCount());
            assertTrue(cargo.getItem(0).isEmpty());
            assertTrue(MinecraftStarterSeeding.pickup(stock, slot, cargo));
            assertTrue(MinecraftStarterSeeding.carried(cargo, crop));
        }
    }

    @Test
    void recoveryAcceptsOnlySavedCargoAndChecksFullStackCapacity() {
        for (var item : new Item[]{Items.OAK_LOG, Items.COBBLESTONE, Items.COAL, Items.RAW_IRON}) {
            assertTrue(MinecraftWorkCargo.recoverable(stack(item, 5)));
            assertFalse(MinecraftWorkCargo.recoverable(stack(item, 6)));
        }
        assertFalse(MinecraftWorkCargo.recoverable(ItemStack.EMPTY));
        assertTrue(MinecraftWorkCargo.recoverable(stack(Items.BREAD, 1)));
        assertFalse(MinecraftFarmCargo.ordinary(stack(Items.BREAD, 1)));
        assertFalse(MinecraftWorkCargo.recoverable(stack(Items.STICK, 1)));
        for (var item : new Item[]{Items.WHEAT, Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO,
                Items.POISONOUS_POTATO, Items.BEETROOT, Items.BEETROOT_SEEDS, Items.PUMPKIN, Items.PUMPKIN_SEEDS,
                Items.MELON_SLICE, Items.MELON_SEEDS, Items.SUGAR_CANE}) {
            var fullCrop = stack(item, 64);
            assertTrue(MinecraftWorkCargo.recoverable(fullCrop));
            assertTrue(MinecraftWorkCargo.room(new SimpleContainer(1), fullCrop));
            assertFalse(MinecraftWorkCargo.recoverable(stack(item, 65)));
            fullCrop.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Reserved crop"));
            assertFalse(MinecraftWorkCargo.recoverable(fullCrop));
        }
        var carrier = new SimpleContainer(stack(Items.OAK_LOG, 3));
        var stock = new SimpleContainer(stack(Items.OAK_LOG, 62));
        assertFalse(MinecraftWorkCargo.room(stock, carrier.getItem(0)));
        assertFalse(MinecraftWorkCargo.room(null, carrier.getItem(0)));
        assertEquals(3, carrier.getItem(0).getCount());
        stock.getItem(0).shrink(1);
        assertTrue(MinecraftWorkCargo.room(stock, carrier.getItem(0)));
        assertEquals(3, MinecraftWorkCargo.deposit(carrier, stock));
        assertTrue(carrier.getItem(0).isEmpty());
        assertEquals(64, stock.getItem(0).getCount());
    }
}
