package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Full-fit return of ordinary food cargo. No partial native inventory mutation. */
final class MinecraftMealReturn {
    private MinecraftMealReturn() {}

    static final class Plan {
        private final Container stock;
        private final NonNullList<ItemStack> observed;
        private final NonNullList<ItemStack> replacement;
        private boolean attempted;

        private Plan(Container stock, NonNullList<ItemStack> observed, NonNullList<ItemStack> replacement) {
            this.stock = stock;
            this.observed = observed;
            this.replacement = replacement;
        }

        boolean commit(Container destination, Consumer<NonNullList<ItemStack>> publish) {
            if (attempted) return false;
            attempted = true;
            if (stock != destination || destination.getContainerSize() != observed.size()) return false;
            for (int i = 0; i < observed.size(); i++) {
                if (!ItemStack.matches(observed.get(i), destination.getItem(i))) return false;
            }
            publish.accept(copy(replacement));
            return true;
        }
    }

    /** Caller independently authorizes the loaded stock and its settlement. */
    static Plan prepare(Container stock, MinecraftMealCargo held) {
        return prepare(stock, held, food -> new ItemStack(food.item()));
    }

    /** Unit tests supply initialized item holders; production uses the native registry. */
    static Plan prepare(Container stock, MinecraftMealCargo held, Function<MinecraftMealCargo.Food, ItemStack> stacks) {
        if (stock == null || held == null || !held.valid()) return null;
        var observed = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < observed.size(); i++) observed.set(i, stock.getItem(i).copy());
        var replacement = copy(observed);
        for (var portion : held.portions()) {
            var item = stacks.apply(portion.food());
            if (item.isEmpty() || !item.is(portion.food().item()) || item.getCount() != 1
                    || !item.getComponentsPatch().isEmpty()) return null;
            int remaining = portion.count();
            // Merge only into ordinary stacks of the identical food.
            for (int i = 0; i < replacement.size() && remaining > 0; i++) {
                var current = replacement.get(i);
                if (current.isEmpty() || !current.is(item.getItem()) || !current.getComponentsPatch().isEmpty()
                        || !stock.canPlaceItem(i, item)) continue;
                int limit = Math.min(stock.getMaxStackSize(), current.getMaxStackSize());
                int moved = Math.min(remaining, Math.max(0, limit - current.getCount()));
                current.grow(moved);
                remaining -= moved;
            }
            for (int i = 0; i < replacement.size() && remaining > 0; i++) {
                if (!replacement.get(i).isEmpty() || !stock.canPlaceItem(i, item)) continue;
                int moved = Math.min(remaining, Math.min(stock.getMaxStackSize(), item.getMaxStackSize()));
                if (moved <= 0) continue;
                replacement.set(i, item.copyWithCount(moved));
                remaining -= moved;
            }
            if (remaining != 0) return null;
        }
        return new Plan(stock, observed, replacement);
    }

    private static NonNullList<ItemStack> copy(NonNullList<ItemStack> source) {
        var result = NonNullList.withSize(source.size(), ItemStack.EMPTY);
        for (int i = 0; i < source.size(); i++) result.set(i, source.get(i).copy());
        return result;
    }
}
