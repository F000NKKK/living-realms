package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenPocketInventoryTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count, int max) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, max).build()), count);
    }

    @Test
    void multipleLooseDropsRemainSeparateAndSnapshotsDoNotAlias() {
        var pockets = new CitizenPocketInventory();
        var sticks = stack(Items.STICK, 5, 64);
        assertTrue(pockets.insert(FIRST, sticks).isEmpty());
        assertTrue(pockets.insert(FIRST, stack(Items.STICK, 2, 64)).isEmpty());
        assertTrue(pockets.insert(FIRST, stack(Items.APPLE, 3, 64)).isEmpty());
        assertTrue(pockets.insert(SECOND, stack(Items.STICK, 1, 64)).isEmpty());
        assertEquals(5, sticks.getCount());
        assertEquals(7, pockets.contents(FIRST).getFirst().getCount());
        assertTrue(pockets.contents(FIRST).get(1).is(Items.APPLE));
        assertEquals(3, pockets.contents(FIRST).get(1).getCount());
        assertEquals(1, pockets.contents(SECOND).getFirst().getCount());
        pockets.contents(FIRST).getFirst().setCount(1);
        assertEquals(7, pockets.contents(FIRST).getFirst().getCount());
    }

    @Test
    void playerSizedInventoryStoresThirtySixIndependentStacksAndReloads() {
        var pockets = new CitizenPocketInventory();
        assertEquals(9, CitizenPocketInventory.HOTBAR_SLOTS);
        assertEquals(27, CitizenPocketInventory.STORAGE_SLOTS);
        assertEquals(36, CitizenPocketInventory.SLOTS);
        for (int i = 0; i < 36; i++) {
            assertTrue(pockets.insert(FIRST, new ItemStack(Items.COBBLESTONE, 64)).isEmpty());
        }
        assertEquals(36, pockets.contents(FIRST).size());
        assertEquals(2304, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertFalse(pockets.canAccept(FIRST, new ItemStack(Items.COBBLESTONE, 1)));
        assertTrue(pockets.insert(SECOND, new ItemStack(Items.COBBLESTONE, 1)).isEmpty());
        var encoded = CitizenPocketInventory.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE,
                pockets).getOrThrow();
        var restored = CitizenPocketInventory.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,
                encoded).getOrThrow();
        assertEquals(36, restored.contents(FIRST).size());
        assertEquals(2304, restored.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(1, restored.contents(SECOND).getFirst().getCount());
        assertFalse(restored.canAccept(FIRST, new ItemStack(Items.COBBLESTONE, 1)));
    }

    @Test
    void previousNineStackArchiveRemainsReadableWithRoomForMore() {
        var pockets = new CitizenPocketInventory();
        for (int i = 0; i < 9; i++) {
            assertTrue(pockets.insert(FIRST, new ItemStack(Items.COBBLESTONE, 64)).isEmpty());
        }
        var encoded = CitizenPocketInventory.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE,
                pockets).getOrThrow();
        var restored = CitizenPocketInventory.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,
                encoded).getOrThrow();
        assertEquals(9, restored.contents(FIRST).size());
        assertTrue(restored.insert(FIRST, new ItemStack(Items.APPLE, 3)).isEmpty());
        assertEquals(10, restored.contents(FIRST).size());
    }

    @Test
    void fullInventoryLeavesAllUnacceptedItemsInTheWorld() {
        var pockets = new CitizenPocketInventory();
        for (int i = 1; i < CitizenPocketInventory.SLOTS; i++) {
            assertTrue(pockets.insert(FIRST, stack(Items.IRON_SHOVEL, 1, 1)).isEmpty());
        }
        assertTrue(pockets.insert(FIRST, stack(Items.STICK, 60, 64)).isEmpty());
        var rest = pockets.insert(FIRST, stack(Items.STICK, 10, 64));
        assertEquals(6, rest.getCount());
        assertEquals(64, pockets.contents(FIRST).getLast().getCount());
        var apple = stack(Items.APPLE, 1, 64);
        assertSame(apple, pockets.insert(FIRST, apple));
    }
}
