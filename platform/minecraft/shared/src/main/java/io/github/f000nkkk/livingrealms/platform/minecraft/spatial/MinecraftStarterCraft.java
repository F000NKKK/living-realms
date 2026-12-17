package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/** The one starter order: vanilla oak log to four planks, then a 2×2 crafting table. */
final class MinecraftStarterCraft {
    private static final Identifier PLANKS = Identifier.withDefaultNamespace("oak_planks");
    private static final Identifier BENCH = Identifier.withDefaultNamespace("crafting_table");

    record Plan(int input, ItemStack debit, int output, ItemStack destination) {}

    private MinecraftStarterCraft() {}

    static Optional<Plan> plan(ServerLevel world, BarrelBlockEntity barrel) {
        return bench(world).isPresent() ? planSlots(barrel) : Optional.empty();
    }

    static Optional<Plan> planSlots(Container barrel) {
        int input = -1;
        int singleton = -1;
        int empty = -1;
        for (int slot = 0; slot < barrel.getContainerSize(); slot++) {
            var stack = barrel.getItem(slot);
            if (stack.is(Items.CRAFTING_TABLE)) return Optional.empty();
            if (stack.is(Items.OAK_LOG) && stack.getComponentsPatch().isEmpty()) {
                if (input < 0) input = slot;
                if (singleton < 0 && stack.getCount() == 1) singleton = slot;
            }
            if (empty < 0 && stack.isEmpty()) empty = slot;
        }
        // Reuse a slot that crafting actually frees, even if an earlier log
        // stack would leave no room. Do not disturb unrelated stock.
        if (singleton >= 0) input = singleton;
        if (input < 0) return Optional.empty();
        var log = barrel.getItem(input);
        int target = log.getCount() == 1 ? input : empty;
        if (target < 0) return Optional.empty();
        return Optional.of(new Plan(input, log.copy(), target, barrel.getItem(target).copy()));
    }

    static boolean apply(ServerLevel world, BarrelBlockEntity barrel, Plan approved) {
        if (!(barrel instanceof BarrelInventoryInvoker invoker)) return false;
        var replacement = bench(world).flatMap(result -> replacement(barrel, approved, result));
        if (replacement.isEmpty()) return false;
        invoker.livingRealms$replaceItems(replacement.orElseThrow());
        barrel.setChanged();
        return true;
    }

    static Optional<NonNullList<ItemStack>> replacement(Container barrel, Plan approved, ItemStack result) {
        if (!ItemStack.matches(barrel.getItem(approved.input()), approved.debit())
                || !ItemStack.matches(barrel.getItem(approved.output()), approved.destination())) return Optional.empty();
        var items = NonNullList.withSize(barrel.getContainerSize(), ItemStack.EMPTY);
        for (int slot = 0; slot < items.size(); slot++) {
            var old = barrel.getItem(slot);
            if (old.is(Items.CRAFTING_TABLE)) return Optional.empty();
            items.set(slot, old.copy());
        }
        if (approved.input() != approved.output()) {
            items.set(approved.input(), approved.debit().copyWithCount(approved.debit().getCount() - 1));
        }
        items.set(approved.output(), result);
        return Optional.of(items);
    }

    private static Optional<ItemStack> bench(ServerLevel world) {
        var boards = vanilla(world, PLANKS, CraftingInput.of(1, 1, List.of(new ItemStack(Items.OAK_LOG))),
                Items.OAK_PLANKS, 4);
        if (boards.isEmpty()) return Optional.empty();
        var board = boards.orElseThrow().copyWithCount(1);
        return vanilla(world, BENCH, CraftingInput.of(2, 2, List.of(board, board.copy(), board.copy(), board.copy())),
                Items.CRAFTING_TABLE, 1);
    }

    static Optional<ItemStack> vanilla(ServerLevel world, Identifier recipe, CraftingInput input,
            Item output, int count) {
        return MinecraftVanillaRecipes.byKey(world, ResourceKey.create(Registries.RECIPE, recipe))
                .filter(holder -> holder.value() instanceof CraftingRecipe)
                .map(holder -> (CraftingRecipe) holder.value())
                .filter(crafting -> crafting.matches(input, world))
                .filter(crafting -> crafting.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty))
                .map(crafting -> crafting.assemble(input))
                .filter(stack -> stack.is(output) && stack.getCount() == count && stack.getComponentsPatch().isEmpty());
    }
}
