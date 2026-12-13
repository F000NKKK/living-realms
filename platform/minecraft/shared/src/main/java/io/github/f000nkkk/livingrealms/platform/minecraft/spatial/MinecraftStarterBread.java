package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/** A single approved bread recipe; no output without verified ingredients and storage. */
final class MinecraftStarterBread {
    private static final Identifier RECIPE = Identifier.withDefaultNamespace("bread");
    record Slot(int index, ItemStack before, ItemStack after) {}
    record Plan(List<Slot> slots) {
        Plan { slots = List.copyOf(slots); }
    }

    private MinecraftStarterBread() {}

    static Optional<ItemStack> vanilla(ServerLevel world) {
        var wheat = new ItemStack(Items.WHEAT);
        return MinecraftStarterCraft.vanilla(world, RECIPE,
                CraftingInput.of(3, 1, List.of(wheat, wheat.copy(), wheat.copy())), Items.BREAD, 1);
    }

    /** Count only ordinary edible bread in the assigned stock, not virtual production. */
    static long stockCount(Container stock) {
        if (stock == null) return 0;
        long count = 0;
        for (int i = 0; i < stock.getContainerSize(); i++) {
            var stack = stock.getItem(i);
            if (stack.is(Items.BREAD) && !stack.isEmpty() && stack.getComponentsPatch().isEmpty()
                    && stack.getCount() <= stack.getMaxStackSize()) count += stack.getCount();
        }
        return count;
    }

    static boolean needsRestock(Container stock, int target) {
        return stock != null && (target == 16 || target == 32 || target == 64) && stockCount(stock) < target;
    }

    static Optional<Plan> plan(Container stock, ItemStack output) {
        if (stock == null || !output.is(Items.BREAD) || output.getCount() != 1
                || !output.getComponentsPatch().isEmpty()) return Optional.empty();
        var replacement = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < replacement.size(); i++) replacement.set(i, stock.getItem(i).copy());
        if (!MinecraftStarterTools.take(replacement, Items.WHEAT, 3)
                || !MinecraftStarterTools.store(replacement, output)) return Optional.empty();
        var changes = new ArrayList<Slot>(4);
        for (int i = 0; i < replacement.size(); i++) {
            var before = stock.getItem(i);
            var after = replacement.get(i);
            if (!ItemStack.matches(before, after)) changes.add(new Slot(i, before.copy(), after));
        }
        return Optional.of(new Plan(changes));
    }

    static boolean current(Container stock, Plan plan) {
        return stock != null && !plan.slots().isEmpty() && plan.slots().stream().allMatch(slot ->
                slot.index() >= 0 && slot.index() < stock.getContainerSize()
                        && ItemStack.matches(stock.getItem(slot.index()), slot.before()));
    }

    static boolean apply(ServerLevel world, BarrelBlockEntity stock, Plan approved) {
        if (!world.getServer().isSameThread() || !(stock instanceof BarrelInventoryInvoker invoker)
                || !current(stock, approved)) return false;
        var fresh = vanilla(world).flatMap(output -> plan(stock, output));
        if (fresh.isEmpty() || !same(approved, fresh.orElseThrow())) return false;
        var replacement = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < replacement.size(); i++) replacement.set(i, stock.getItem(i).copy());
        for (var slot : approved.slots()) replacement.set(slot.index(), slot.after().copy());
        invoker.livingRealms$replaceItems(replacement);
        stock.setChanged();
        return true;
    }

    private static boolean same(Plan a, Plan b) {
        if (a.slots().size() != b.slots().size()) return false;
        for (int i = 0; i < a.slots().size(); i++) {
            var x = a.slots().get(i);
            var y = b.slots().get(i);
            if (x.index() != y.index() || !ItemStack.matches(x.before(), y.before())
                    || !ItemStack.matches(x.after(), y.after())) return false;
        }
        return true;
    }
}
