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

/** A single approved bread recipe with real ingredient and output custody. */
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
                || !MinecraftStarterTools.store(replacement, output, stock.getMaxStackSize())) return Optional.empty();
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

    /** Revalidate the approved recipe and capacity, but remove only ingredients at pickup. */
    static Optional<NonNullList<ItemStack>> pickupSlots(Container stock, Plan approved, ItemStack output) {
        if (!current(stock, approved)) return Optional.empty();
        var fresh = plan(stock, output);
        if (fresh.isEmpty() || !same(approved, fresh.orElseThrow())) return Optional.empty();
        var replacement = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < replacement.size(); i++) replacement.set(i, stock.getItem(i).copy());
        return MinecraftStarterTools.take(replacement, Items.WHEAT, 3)
                ? Optional.of(replacement) : Optional.empty();
    }

    static boolean pickup(ServerLevel world, BarrelBlockEntity stock, Plan approved, Container cargo) {
        if (!world.getServer().isSameThread() || !(stock instanceof BarrelInventoryInvoker invoker)
                || !cargo.getItem(0).isEmpty()) return false;
        var replacement = vanilla(world).flatMap(output -> pickupSlots(stock, approved, output));
        if (replacement.isEmpty()) return false;
        invoker.livingRealms$replaceItems(replacement.orElseThrow());
        stock.setChanged();
        cargo.setItem(0, new ItemStack(Items.WHEAT, 3));
        return true;
    }

    static boolean ingredients(Container cargo) {
        return MinecraftWorkCargo.ordinary(cargo.getItem(0), Items.WHEAT, 3);
    }

    static boolean product(Container cargo) {
        return MinecraftWorkCargo.ordinary(cargo.getItem(0), Items.BREAD, 1);
    }

    /** The recipe transforms exactly one retained ingredient stack, not the remote barrel. */
    static boolean craftCargo(Container cargo, ItemStack output) {
        if (!ingredients(cargo) || !MinecraftWorkCargo.ordinary(output, Items.BREAD, 1)) return false;
        cargo.setItem(0, output.copy());
        return true;
    }

    static boolean craft(ServerLevel world, Container cargo) {
        return world.getServer().isSameThread() && vanilla(world).filter(output -> craftCargo(cargo, output)).isPresent();
    }

    static boolean deliver(Container stock, Container cargo) {
        return product(cargo) && MinecraftWorkCargo.room(stock, cargo.getItem(0))
                && MinecraftWorkCargo.deposit(cargo, stock) == 1;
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
