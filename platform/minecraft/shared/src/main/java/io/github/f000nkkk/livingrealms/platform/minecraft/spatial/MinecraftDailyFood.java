package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/** Bounded settlement-level food debit. No individual eating animation or hunger simulation. */
final class MinecraftDailyFood {
    static final int PLANTING_RESERVE = 4;
    record Plan(long demand, int consumed, NonNullList<ItemStack> replacement) {}
    private MinecraftDailyFood() {}

    static long demand(int residents) {
        if (residents < 0) throw new IllegalArgumentException("Negative population");
        return (long) residents * CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN;
    }

    static Plan plan(Container stock, int residents) {
        long demand = demand(residents);
        var replacement = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        long carrots = 0, potatoes = 0;
        for (int i = 0; i < replacement.size(); i++) {
            var stack = stock.getItem(i);
            replacement.set(i, stack.copy());
            if (!ordinary(stack)) continue;
            if (stack.is(Items.CARROT)) carrots += stack.getCount();
            if (stack.is(Items.POTATO)) potatoes += stack.getCount();
        }
        int consumed = 0;
        // Prefer finished food, then vegetables; keep replanting stock.
        for (var item : new net.minecraft.world.item.Item[]{Items.BREAD, Items.BAKED_POTATO,
                Items.APPLE, Items.MELON_SLICE, Items.BEETROOT, Items.CARROT, Items.POTATO}) {
            long available = item == Items.CARROT ? Math.max(0, carrots - PLANTING_RESERVE)
                    : item == Items.POTATO ? Math.max(0, potatoes - PLANTING_RESERVE) : Long.MAX_VALUE;
            for (int i = 0; i < replacement.size() && consumed < demand && available > 0; i++) {
                var stack = replacement.get(i);
                if (!stack.is(item) || !ordinary(stack)) continue;
                int debit = (int) Math.min(Math.min(demand - consumed, available), stack.getCount());
                stack.shrink(debit);
                consumed += debit;
                available -= debit;
            }
        }
        return new Plan(demand, consumed, replacement);
    }

    private static boolean ordinary(ItemStack stack) {
        return !stack.isEmpty() && stack.getComponentsPatch().isEmpty()
                && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean apply(BarrelBlockEntity stock, Plan plan) {
        if (!(stock instanceof BarrelInventoryInvoker invoker)) return false;
        if (plan.consumed() != 0) {
            invoker.livingRealms$replaceItems(plan.replacement());
            stock.setChanged();
        }
        return true;
    }
}
