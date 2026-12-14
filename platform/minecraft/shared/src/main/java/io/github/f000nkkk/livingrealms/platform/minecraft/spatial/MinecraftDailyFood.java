package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import java.util.function.Consumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/** Bounded food debit against one exact observed stock. No native mutation before confirmation. */
final class MinecraftDailyFood {
    static final int PLANTING_RESERVE = 4;
    static final class Plan {
        private final Container source;
        private final long demand;
        private final int consumed;
        private final ItemStack firstFood;
        private final List<MinecraftMealCargo.Portion> portions;
        private final NonNullList<ItemStack> observed;
        private final NonNullList<ItemStack> replacement;
        private boolean attempted;
        private boolean committed;
        private boolean cargoReserved;
        private boolean cargoClaimed;

        private Plan(Container source, long demand, int consumed, NonNullList<ItemStack> observed,
                NonNullList<ItemStack> replacement, ItemStack firstFood, List<MinecraftMealCargo.Portion> portions) {
            this.source = source;
            this.demand = demand;
            this.consumed = consumed;
            this.observed = observed;
            this.replacement = replacement;
            this.firstFood = firstFood;
            this.portions = List.copyOf(portions);
        }

        long demand() { return demand; }
        int consumed() { return consumed; }
        /** Representative actual debit, for a renderer cue only after successful publication. */
        ItemStack firstFood() { return firstFood.copy(); }
        List<MinecraftMealCargo.Portion> portions() { return portions; }
        NonNullList<ItemStack> replacement() { return copy(replacement); }

        /** Reserve this exact debit for one cargo preparation, before native mutation. */
        boolean reserveCargo() {
            if (attempted || cargoReserved) return false;
            cargoReserved = true;
            return true;
        }

        /** Only a successful native debit can yield custody, and only once. */
        boolean claimCargo() {
            if (!committed || !cargoReserved || cargoClaimed) return false;
            cargoClaimed = true;
            return true;
        }

        /** Owner-thread only. Refusal and callback failure both retire the plan. */
        boolean commit(Container stock, Consumer<NonNullList<ItemStack>> publish) {
            if (attempted) return false;
            attempted = true;
            if (stock != source || stock.getContainerSize() != observed.size()) return false;
            for (int i = 0; i < observed.size(); i++) {
                if (!ItemStack.matches(observed.get(i), stock.getItem(i))) return false;
            }
            if (consumed != 0) publish.accept(copy(replacement));
            committed = true;
            return true;
        }

        private static NonNullList<ItemStack> copy(NonNullList<ItemStack> source) {
            var result = NonNullList.withSize(source.size(), ItemStack.EMPTY);
            for (int i = 0; i < source.size(); i++) result.set(i, source.get(i).copy());
            return result;
        }
    }
    private MinecraftDailyFood() {}

    static long demand(int residents) {
        if (residents < 0) throw new IllegalArgumentException("Negative population");
        return (long) residents * CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN;
    }

    static Plan plan(Container stock, int residents) {
        return planUnits(stock, demand(residents));
    }

    /** One future physical meal, at most the ordinary daily ration. */
    static Plan planMeal(Container stock, int units) {
        if (units < 1 || units > CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN)
            throw new IllegalArgumentException("Invalid meal size");
        return planUnits(stock, units);
    }

    private static Plan planUnits(Container stock, long demand) {
        var observed = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        var replacement = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        long carrots = 0, potatoes = 0;
        for (int i = 0; i < replacement.size(); i++) {
            var stack = stock.getItem(i);
            observed.set(i, stack.copy());
            replacement.set(i, stack.copy());
            if (!ordinary(stack)) continue;
            if (stack.is(Items.CARROT)) carrots += stack.getCount();
            if (stack.is(Items.POTATO)) potatoes += stack.getCount();
        }
        int consumed = 0;
        ItemStack firstFood = ItemStack.EMPTY;
        // Prefer finished food, then vegetables; keep replanting stock.
        var portions = new ArrayList<MinecraftMealCargo.Portion>();
        for (var food : MinecraftMealCargo.Food.values()) {
            var item = food.item();
            int before = consumed;
            long available = item == Items.CARROT ? Math.max(0, carrots - PLANTING_RESERVE)
                    : item == Items.POTATO ? Math.max(0, potatoes - PLANTING_RESERVE) : Long.MAX_VALUE;
            for (int i = 0; i < replacement.size() && consumed < demand && available > 0; i++) {
                var stack = replacement.get(i);
                if (!stack.is(item) || !ordinary(stack)) continue;
                int debit = (int) Math.min(Math.min(demand - consumed, available), stack.getCount());
                if (debit > 0 && firstFood.isEmpty()) firstFood = stack.copyWithCount(1);
                stack.shrink(debit);
                consumed += debit;
                available -= debit;
            }
            if (consumed > before) portions.add(new MinecraftMealCargo.Portion(food, consumed - before));
        }
        return new Plan(stock, demand, consumed, observed, replacement, firstFood, portions);
    }

    private static boolean ordinary(ItemStack stack) {
        return !stack.isEmpty() && stack.getComponentsPatch().isEmpty()
                && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean apply(BarrelBlockEntity stock, Plan plan) {
        if (!(stock instanceof BarrelInventoryInvoker invoker)) return false;
        return plan.commit(stock, items -> {
            invoker.livingRealms$replaceItems(items);
            stock.setChanged();
        });
    }
}
