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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MinecraftStarterCraftTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @Test
    void consumesOneLogAndPreparesOnlyOneTableWithoutEditingTheInputContainer() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 4), stack(Items.COBBLESTONE, 16), ItemStack.EMPTY);
        var plan = MinecraftStarterCraft.planSlots(bin).orElseThrow();
        var next = MinecraftStarterCraft.replacement(bin, plan, stack(Items.CRAFTING_TABLE, 1)).orElseThrow();
        assertEquals(4, bin.getItem(0).getCount());
        assertTrue(bin.getItem(2).isEmpty());
        assertEquals(3, next.getFirst().getCount());
        assertEquals(16, next.get(1).getCount());
        assertTrue(next.get(2).is(Items.CRAFTING_TABLE));
        assertEquals(1, next.get(2).getCount());
    }

    @Test
    void reservesTheSlotWhenTheOnlyInputWillBeConsumedAndRefusesFullOrStaleStock() {
        var last = new SimpleContainer(stack(Items.OAK_LOG, 1), stack(Items.COBBLESTONE, 1));
        var plan = MinecraftStarterCraft.planSlots(last).orElseThrow();
        assertEquals(0, plan.output());
        assertTrue(MinecraftStarterCraft.replacement(last, plan, stack(Items.CRAFTING_TABLE, 1))
                .orElseThrow().getFirst().is(Items.CRAFTING_TABLE));
        last.setItem(0, stack(Items.OAK_LOG, 2));
        assertTrue(MinecraftStarterCraft.planSlots(last).isEmpty());
        assertTrue(MinecraftStarterCraft.replacement(last, plan, stack(Items.CRAFTING_TABLE, 1)).isEmpty());
        last.setItem(1, stack(Items.CRAFTING_TABLE, 1));
        assertTrue(MinecraftStarterCraft.planSlots(last).isEmpty());
    }
    @Test
    void fullBarrelCanReuseALaterPlainSingletonWithoutTouchingOtherStock() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 8), stack(Items.COBBLESTONE, 2),
                stack(Items.OAK_LOG, 1));
        var plan = MinecraftStarterCraft.planSlots(bin).orElseThrow();
        assertEquals(2, plan.input());
        assertEquals(2, plan.output());
        var next = MinecraftStarterCraft.replacement(bin, plan, stack(Items.CRAFTING_TABLE, 1)).orElseThrow();
        assertEquals(8, next.getFirst().getCount());
        assertEquals(2, next.get(1).getCount());
        assertTrue(next.getLast().is(Items.CRAFTING_TABLE));
        assertEquals(1, bin.getItem(2).getCount());
    }

}
