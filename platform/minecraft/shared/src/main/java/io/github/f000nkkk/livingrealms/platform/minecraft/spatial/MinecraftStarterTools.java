package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Starter pickaxe orders use one vanilla recipe each, with a wooden-material preparation step. */
final class MinecraftStarterTools {
    private static final int PLANKS_FOR_STICKS = 2;
    private static final int HEAD_ITEMS = 3;
    private static final int STICKS_FOR_PICKAXE = 2;
    private static final int LOGS = 2;
    static final int AUTOMATIC_LOG_TARGET = LOGS * 2;

    record Output(ItemStack pickaxe, ItemStack planks, ItemStack sticks) {
        Output {
            pickaxe = pickaxe.copy();
            planks = planks.copy();
            sticks = sticks.copy();
        }

        @Override public ItemStack pickaxe() { return pickaxe.copy(); }
        @Override public ItemStack planks() { return planks.copy(); }
        @Override public ItemStack sticks() { return sticks.copy(); }
    }
    record Slot(int index, ItemStack before, ItemStack after) {
        Slot {
            before = before.copy();
            after = after.copy();
        }

        @Override public ItemStack before() { return before.copy(); }
        @Override public ItemStack after() { return after.copy(); }
    }
    enum Tier { WOODEN, STONE, IRON }
    record Plan(Tier tier, List<Slot> slots) {
        Plan { slots = List.copyOf(slots); }
    }

    private MinecraftStarterTools() {}

    /** Automatic bootstrap spends two logs only when at least two will remain.
     * Any usable ordinary stone-mining tool already satisfies the demand. */
    static boolean needsStarterPickaxe(Container stock) {
        return stock != null && needsStarterPickaxe(stock, MinecraftWorkTools.forBlock(stock,
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 1).isSome());
    }

    /** Separate the stock demand rule from the native, registry-backed tool classification. */
    static boolean needsStarterPickaxe(Container stock, boolean suitableTool) {
        if (stock == null || suitableTool) return false;
        int logs = 0;
        for (int i = 0; i < stock.getContainerSize(); i++) {
            var stack = stock.getItem(i);
            if (stack.is(Items.OAK_LOG) && stack.getComponentsPatch().isEmpty()) {
                logs += stack.getCount();
                if (logs >= AUTOMATIC_LOG_TARGET) return true;
            }
        }
        return false;
    }

    /** Check whether existing processed materials can bootstrap a tool without harvesting logs. */
    static boolean hasProcessedIngredients(Container stock, Tier tier) {
        if (stock == null || tier == Tier.WOODEN) return false;
        var snapshot = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < snapshot.size(); i++) snapshot.set(i, stock.getItem(i).copy());
        var head = tier == Tier.IRON ? Items.IRON_INGOT : Items.COBBLESTONE;
        return take(snapshot, head, HEAD_ITEMS) && take(snapshot, Items.STICK, STICKS_FOR_PICKAXE);
    }

    static boolean needsStarterLogs(io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Stock stock,
            boolean suitableTool) {
        return !suitableTool && io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.needsRestock(
                stock, AUTOMATIC_LOG_TARGET);
    }

    /** Select the first feasible registered recipe, preserving the wooden bootstrap reserve. */
    static Option<Plan> automaticPlan(ServerLevel world, Container stock, boolean supplyNeeded) {
        if (!supplyNeeded || stock == null || MinecraftWorkTools.forBlock(stock,
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 1).isSome()) return none();
        for (var tier : List.of(Tier.STONE, Tier.IRON, Tier.WOODEN)) {
            if (tier == Tier.WOODEN ? !needsStarterPickaxe(stock, false)
                    : !hasProcessedIngredients(stock, tier)) continue;
            var candidate = vanilla(world, tier).andThen(output -> plan(stock, output, tier));
            if (candidate.isSome()) return candidate;
        }
        return none();
    }

    static Option<Output> vanilla(ServerLevel world, Tier tier) {
        if (tier == Tier.STONE || tier == Tier.IRON) {
            var head = tier == Tier.STONE ? Items.COBBLESTONE : Items.IRON_INGOT;
            var result = tier == Tier.STONE ? Items.STONE_PICKAXE : Items.IRON_PICKAXE;
            var pick = pickaxe(world, result, new ItemStack(head), new ItemStack(Items.STICK));
            return pick.map(value -> new Output(value, ItemStack.EMPTY, ItemStack.EMPTY));
        }
        var plankBatch = MinecraftStarterCraft.vanilla(world,
                CraftingInput.of(1, 1, List.of(new ItemStack(Items.OAK_LOG))), Items.OAK_PLANKS, 4);
        if (plankBatch.isEmpty()) return none();
        var plank = plankBatch.orElseThrow().copyWithCount(1);
        var stickBatch = MinecraftStarterCraft.vanilla(world,
                CraftingInput.of(1, 2, List.of(plank, plank.copy())), Items.STICK, 4);
        if (stickBatch.isEmpty()) return none();
        var stick = stickBatch.orElseThrow().copyWithCount(1);
        return pickaxe(world, Items.WOODEN_PICKAXE, plank, stick).map(pick -> new Output(pick,
                plank.copyWithCount(LOGS * plankBatch.orElseThrow().getCount() - PLANKS_FOR_STICKS - HEAD_ITEMS),
                stick.copyWithCount(stickBatch.orElseThrow().getCount() - STICKS_FOR_PICKAXE)));
    }

    private static Option<ItemStack> pickaxe(ServerLevel world, Item result,
            ItemStack head, ItemStack stick) {
        var empty = ItemStack.EMPTY;
        var pick = MinecraftStarterCraft.vanilla(world,
                CraftingInput.of(3, 3,
                        List.of(head, head.copy(), head.copy(), empty, stick, empty, empty, stick.copy(), empty)),
                result, 1);
        return pick.isEmpty() ? none() : some(pick.orElseThrow());
    }

    static Option<Plan> plan(Container stock, Output result, Tier tier) {
        if (stock == null) return none();
        var expectedTool = switch (tier) {
            case WOODEN -> Items.WOODEN_PICKAXE;
            case STONE -> Items.STONE_PICKAXE;
            case IRON -> Items.IRON_PICKAXE;
        };
        var tool = result.pickaxe();
        if (!tool.is(expectedTool) || tool.getCount() != 1) return none();
        var current = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < current.size(); i++) current.set(i, stock.getItem(i).copy());
        boolean ingredients = switch (tier) {
            case WOODEN -> take(current, Items.OAK_LOG, LOGS);
            case STONE -> take(current, Items.COBBLESTONE, HEAD_ITEMS)
                    && take(current, Items.STICK, STICKS_FOR_PICKAXE);
            case IRON -> take(current, Items.IRON_INGOT, HEAD_ITEMS)
                    && take(current, Items.STICK, STICKS_FOR_PICKAXE);
        };
        int slotLimit = stock.getMaxStackSize();
        if (!ingredients || !store(current, result.planks(), slotLimit)
                || !store(current, result.sticks(), slotLimit)
                || !store(current, result.pickaxe(), slotLimit)) return none();
        var changed = new ArrayList<Slot>(6);
        for (int i = 0; i < current.size(); i++) {
            var before = stock.getItem(i);
            var after = current.get(i);
            if (!ItemStack.matches(before, after)) changed.add(new Slot(i, before.copy(), after));
        }
        return some(new Plan(tier, List.copyOf(changed)));
    }

    static boolean take(NonNullList<ItemStack> slots, Item ingredient, int amount) {
        int owed = amount;
        // Prefer consuming whole small stacks so their slots can hold results.
        for (int priority = 1; priority <= amount + 1 && owed > 0; priority++) {
            for (int i = 0; i < slots.size() && owed > 0; i++) {
                var stack = slots.get(i);
                if (Math.min(stack.getCount(), amount + 1) != priority
                        || !stack.is(ingredient) || !stack.getComponentsPatch().isEmpty()) continue;
                int count = Math.min(owed, stack.getCount());
                stack.shrink(count);
                owed -= count;
            }
        }
        return owed == 0;
    }

    static boolean store(NonNullList<ItemStack> slots, ItemStack output, int slotLimit) {
        if (output.isEmpty()) return true;
        if (slotLimit <= 0) return false;
        int remaining = output.getCount();
        for (int i = 0; remaining > 0 && i < slots.size(); i++) {
            var present = slots.get(i);
            if (!present.isEmpty() && ItemStack.isSameItemSameComponents(present, output)) {
                int limit = Math.min(slotLimit, Math.min(present.getMaxStackSize(), output.getMaxStackSize()));
                int count = Math.min(remaining, Math.max(0, limit - present.getCount()));
                if (count > 0) {
                    present.grow(count);
                    remaining -= count;
                }
            }
        }
        for (int i = 0; remaining > 0 && i < slots.size(); i++) {
            if (slots.get(i).isEmpty()) {
                int count = Math.min(remaining, Math.min(slotLimit, output.getMaxStackSize()));
                slots.set(i, output.copyWithCount(count));
                remaining -= count;
            }
        }
        return remaining == 0;
    }

    static boolean current(Container stock, Plan plan) {
        if (stock == null || plan.slots().isEmpty()) return false;
        int previous = -1;
        for (var slot : plan.slots()) {
            if (slot.index() <= previous || slot.index() >= stock.getContainerSize()
                    || !ItemStack.matches(stock.getItem(slot.index()), slot.before())) return false;
            previous = slot.index();
        }
        return true;
    }

    /** Automatic crafting is still optional work until the native inventory publication. */
    static boolean automaticPlanCurrent(Container stock, Plan plan, boolean supplyNeeded) {
        if (!supplyNeeded || !current(stock, plan) || MinecraftWorkTools.forBlock(stock,
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 1).isSome()) return false;
        return plan.tier() == Tier.WOODEN ? needsStarterPickaxe(stock, false)
                : hasProcessedIngredients(stock, plan.tier());
    }

    static boolean apply(ServerLevel world, BarrelBlockEntity stock, Plan approved) {
        if (!(stock instanceof BarrelInventoryInvoker invoker) || !current(stock, approved)) return false;
        // Re-run the exact registered recipes and recompute the slot allocation.
        var fresh = vanilla(world, approved.tier()).andThen(output -> plan(stock, output, approved.tier()));
        if (!fresh.isSomeAnd(result -> same(result, approved))) return false;
        var replacement = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < replacement.size(); i++) replacement.set(i, stock.getItem(i).copy());
        for (var slot : approved.slots()) replacement.set(slot.index(), slot.after().copy());
        invoker.livingRealms$replaceItems(replacement);
        stock.setChanged();
        return true;
    }

    private static boolean same(Plan a, Plan b) {
        if (a.tier() != b.tier() || a.slots().size() != b.slots().size()) return false;
        for (int i = 0; i < a.slots().size(); i++) {
            var x = a.slots().get(i);
            var y = b.slots().get(i);
            if (x.index() != y.index() || !ItemStack.matches(x.before(), y.before())
                    || !ItemStack.matches(x.after(), y.after())) return false;
        }
        return true;
    }
}
