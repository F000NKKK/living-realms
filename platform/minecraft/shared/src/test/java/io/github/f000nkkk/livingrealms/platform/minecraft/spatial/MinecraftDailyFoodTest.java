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

final class MinecraftDailyFoodTest {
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
    void consumesFinishedFoodBeforePlantingMaterialAndLeavesStockUntouchedUntilCommit() {
        var stock = new SimpleContainer(stack(Items.CARROT, 8), stack(Items.BREAD, 3),
                stack(Items.POTATO, 7), stack(Items.WHEAT_SEEDS, 8));
        var plan = MinecraftDailyFood.plan(stock, 2);
        assertEquals(6, plan.demand());
        assertEquals(6, plan.consumed());
        assertEquals(5, plan.replacement().get(0).getCount());
        assertTrue(plan.replacement().get(1).isEmpty());
        assertEquals(7, plan.replacement().get(2).getCount());
        assertEquals(8, plan.replacement().get(3).getCount());
        assertEquals(8, stock.getItem(0).getCount());
        assertEquals(3, stock.getItem(1).getCount());
    }

    @Test
    void shortageCannotConsumeSeedReservesOrPoisonousProduce() {
        var stock = new SimpleContainer(stack(Items.CARROT, 3), stack(Items.CARROT, 3),
                stack(Items.POTATO, 5), stack(Items.POISONOUS_POTATO, 20),
                stack(Items.BEETROOT, 1));
        var plan = MinecraftDailyFood.plan(stock, 4);
        assertEquals(12, plan.demand());
        assertEquals(4, plan.consumed());
        assertEquals(4, plan.replacement().get(0).getCount() + plan.replacement().get(1).getCount());
        assertEquals(4, plan.replacement().get(2).getCount());
        assertEquals(20, plan.replacement().get(3).getCount());
        assertTrue(plan.replacement().get(4).isEmpty());
    }

    @Test
    void zeroPopulationDoesNotConsumeAndDemandDoesNotOverflowInt() {
        var stock = new SimpleContainer(stack(Items.BREAD, 5));
        assertEquals(0, MinecraftDailyFood.plan(stock, 0).consumed());
        assertEquals(5, MinecraftDailyFood.plan(stock, 0).replacement().getFirst().getCount());
        assertEquals(3L * Integer.MAX_VALUE, MinecraftDailyFood.demand(Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> MinecraftDailyFood.demand(-1));
    }
}
