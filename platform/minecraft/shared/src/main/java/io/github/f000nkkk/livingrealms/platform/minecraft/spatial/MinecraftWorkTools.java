package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.Blocks;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Chooses the best eligible stock item under the task's own requirements. */
final class MinecraftWorkTools {
    record Slot(int index, ItemStack expected) {
        boolean matches(Container stock) {
            return stock != null && index < stock.getContainerSize()
                    && ItemStack.matches(stock.getItem(index), expected);
        }
    }

    record Fit(int capability, float speed, int remaining) implements Comparable<Fit> {
        @Override public int compareTo(Fit other) {
            int rank = Integer.compare(capability, other.capability);
            if (rank == 0) rank = Float.compare(speed, other.speed);
            if (rank == 0) rank = Integer.compare(remaining, other.remaining);
            return rank;
        }
    }

    private MinecraftWorkTools() {}

    static boolean plainDurableTool(ItemStack tool, ItemStack plain) {
        if (tool.getCount() != 1 || !tool.isDamageableItem()
                || tool.getDamageValue() >= tool.getMaxDamage()) return false;
        var expected = plain.copy();
        expected.setDamageValue(tool.getDamageValue());
        return ItemStack.matches(expected, tool);
    }

    static Option<Slot> axe(Container stock, int requiredDurability) {
        var log = Blocks.OAK_LOG.defaultBlockState();
        return best(stock, stack -> {
            if (!stack.is(holder -> holder.is(ItemTags.AXES))
                    || !plainDurableTool(stack, new ItemStack(stack.getItem()))) return null;
            int remaining = stack.getMaxDamage() - stack.getDamageValue();
            float speed = stack.getDestroySpeed(log);
            return speed > 1 && remaining >= requiredDurability
                    ? new Fit(stack.getMaxDamage(), speed, remaining) : null;
        });
    }

    static Option<Slot> best(Container stock, Function<ItemStack, Fit> rate) {
        if (stock == null) return none();
        int slot = -1;
        Fit best = null;
        for (int i = 0; i < stock.getContainerSize(); i++) {
            var stack = stock.getItem(i);
            if (stack.isEmpty()) continue;
            var fit = rate.apply(stack);
            if (fit != null && (best == null || fit.compareTo(best) > 0)) {
                slot = i;
                best = fit;
            }
        }
        return slot < 0 ? none() : some(new Slot(slot, stock.getItem(slot).copy()));
    }
}
