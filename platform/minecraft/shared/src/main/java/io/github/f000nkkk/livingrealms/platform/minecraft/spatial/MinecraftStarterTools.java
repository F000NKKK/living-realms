package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** One compound workbench recipe: split two logs into a pickaxe and its unspent planks and sticks. */
final class MinecraftStarterTools {
    private static final Identifier PLANKS = Identifier.withDefaultNamespace("oak_planks");
    private static final Identifier STICKS = Identifier.withDefaultNamespace("stick");
    private static final Identifier PICKAXE = Identifier.withDefaultNamespace("wooden_pickaxe");
    private static final int PLANKS_FOR_STICKS = 2;
    private static final int PLANKS_FOR_PICKAXE = 3;
    private static final int STICKS_FOR_PICKAXE = 2;
    private static final int LOGS = 2;

    record Output(ItemStack pickaxe, ItemStack planks, ItemStack sticks) {}
    record Slot(int index, ItemStack before, ItemStack after) {}
    record Plan(List<Slot> slots) {}

    private MinecraftStarterTools() {}

    static Option<Output> vanilla(ServerLevel world) {
        var plankBatch = MinecraftStarterCraft.vanilla(world, PLANKS,
                CraftingInput.of(1, 1, List.of(new ItemStack(Items.OAK_LOG))), Items.OAK_PLANKS, 4);
        if (plankBatch.isEmpty()) return none();
        var plank = plankBatch.orElseThrow().copyWithCount(1);
        var stickBatch = MinecraftStarterCraft.vanilla(world, STICKS,
                CraftingInput.of(1, 2, List.of(plank, plank.copy())), Items.STICK, 4);
        if (stickBatch.isEmpty()) return none();
        var stick = stickBatch.orElseThrow().copyWithCount(1);
        var empty = ItemStack.EMPTY;
        var pick = MinecraftStarterCraft.vanilla(world, PICKAXE,
                CraftingInput.of(3, 3,
                        List.of(plank, plank.copy(), plank.copy(), empty, stick, empty, empty, stick.copy(), empty)),
                Items.WOODEN_PICKAXE, 1);
        return pick.isEmpty() ? none() : some(new Output(pick.orElseThrow(),
                plank.copyWithCount(LOGS * plankBatch.orElseThrow().getCount() - PLANKS_FOR_STICKS - PLANKS_FOR_PICKAXE),
                stick.copyWithCount(stickBatch.orElseThrow().getCount() - STICKS_FOR_PICKAXE)));
    }

    static Option<Plan> plan(Container stock, Output result) {
        var current = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < current.size(); i++) current.set(i, stock.getItem(i).copy());
        int owed = LOGS;
        // Prefer consuming whole small stacks so their slots can hold results.
        for (int priority = 1; priority <= LOGS + 1 && owed > 0; priority++) {
            for (int i = 0; i < current.size() && owed > 0; i++) {
                var stack = current.get(i);
                if (Math.min(stack.getCount(), LOGS + 1) != priority
                        || !stack.is(Items.OAK_LOG) || !stack.getComponentsPatch().isEmpty()) continue;
                int count = Math.min(owed, stack.getCount());
                stack.shrink(count);
                owed -= count;
            }
        }
        if (owed != 0 || !store(current, result.planks()) || !store(current, result.sticks())
                || !store(current, result.pickaxe())) return none();
        var changed = new ArrayList<Slot>(6);
        for (int i = 0; i < current.size(); i++) {
            var before = stock.getItem(i);
            var after = current.get(i);
            if (!ItemStack.matches(before, after)) changed.add(new Slot(i, before.copy(), after));
        }
        return some(new Plan(List.copyOf(changed)));
    }

    private static boolean store(NonNullList<ItemStack> slots, ItemStack output) {
        int remaining = output.getCount();
        for (int i = 0; remaining > 0 && i < slots.size(); i++) {
            var present = slots.get(i);
            if (!present.isEmpty() && ItemStack.isSameItemSameComponents(present, output)) {
                int count = Math.min(remaining, present.getMaxStackSize() - present.getCount());
                if (count > 0) {
                    present.grow(count);
                    remaining -= count;
                }
            }
        }
        for (int i = 0; remaining > 0 && i < slots.size(); i++) {
            if (slots.get(i).isEmpty()) {
                int count = Math.min(remaining, output.getMaxStackSize());
                slots.set(i, output.copyWithCount(count));
                remaining -= count;
            }
        }
        return remaining == 0;
    }

    static boolean current(Container stock, Plan plan) {
        return stock != null && plan.slots().stream()
                .allMatch(slot -> ItemStack.matches(stock.getItem(slot.index()), slot.before()));
    }

    static boolean apply(ServerLevel world, BarrelBlockEntity stock, Plan approved) {
        if (!(stock instanceof BarrelInventoryInvoker invoker) || !current(stock, approved)) return false;
        // Re-run the exact registered recipes and recompute the slot allocation.
        var fresh = vanilla(world).andThen(output -> plan(stock, output));
        if (!fresh.isSomeAnd(result -> same(result, approved))) return false;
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
