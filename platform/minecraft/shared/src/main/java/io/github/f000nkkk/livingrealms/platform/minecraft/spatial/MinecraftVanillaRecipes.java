package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.function.Function;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;

/**
 * The server recipe manager is the only authority for production recipes.
 * Callers provide a vanilla recipe type and its native input shape; this class
 * never maintains a parallel recipe table or predicts an output itself.
 */
final class MinecraftVanillaRecipes {
    record CookingPlan(ResourceKey<Recipe<?>> recipe, ItemStack input, ItemStack output,
            int cookingTime, float experience) {
        CookingPlan {
            input = input.copy();
            output = output.copy();
        }

        @Override public ItemStack input() { return input.copy(); }
        @Override public ItemStack output() { return output.copy(); }
    }

    private MinecraftVanillaRecipes() {}

    static <I extends RecipeInput, T extends Recipe<I>> Optional<RecipeHolder<T>> find(
            ServerLevel level, RecipeType<T> type, I input) {
        if (level == null) return Optional.empty();
        return find(input, candidate -> level.recipeAccess().getRecipeFor(type, candidate, level));
    }

    static <I extends RecipeInput, T extends Recipe<I>> Optional<RecipeHolder<T>> find(
            I input, Function<I, Optional<RecipeHolder<T>>> lookup) {
        if (input == null || input.isEmpty() || lookup == null) return Optional.empty();
        return lookup.apply(input);
    }

    static Optional<RecipeHolder<?>> byKey(ServerLevel level, ResourceKey<Recipe<?>> key) {
        if (level == null || key == null) return Optional.empty();
        return level.recipeAccess().byKey(key);
    }

    /** Select a crafting recipe by its native input and requested product, never by a hard-coded recipe id. */
    static Optional<ItemStack> crafting(ServerLevel level, CraftingInput input, Item expected, int count) {
        if (level == null || input == null || input.isEmpty() || expected == null || count <= 0) {
            return Optional.empty();
        }
        return find(level, RecipeType.CRAFTING, input)
                .filter(holder -> holder.value().matches(input, level))
                .filter(holder -> holder.value().getRemainingItems(input).stream().allMatch(ItemStack::isEmpty))
                .map(holder -> holder.value().assemble(input))
                .filter(stack -> !stack.isEmpty() && stack.is(expected) && stack.getCount() == count
                        && stack.getComponentsPatch().isEmpty())
                .map(ItemStack::copy);
    }

    /** Re-resolve against the live datapack/mod recipe manager before committing a queued job. */
    static <T extends AbstractCookingRecipe> boolean current(ServerLevel level, RecipeType<T> type,
            ItemStack offered, CookingPlan approved) {
        if (approved == null) return false;
        return cooking(level, type, offered).filter(fresh ->
                fresh.recipe().equals(approved.recipe())
                        && ItemStack.matches(fresh.input(), approved.input())
                        && ItemStack.matches(fresh.output(), approved.output())
                        && fresh.cookingTime() == approved.cookingTime()
                        && Float.compare(fresh.experience(), approved.experience()) == 0).isPresent();
    }

    static <T extends AbstractCookingRecipe> Optional<CookingPlan> cooking(
            ServerLevel level, RecipeType<T> type, ItemStack offered) {
        if (offered == null || offered.isEmpty()) return Optional.empty();
        var input = new SingleRecipeInput(offered.copyWithCount(1));
        return find(level, type, input).flatMap(holder -> {
            var recipe = holder.value();
            var output = recipe.assemble(input);
            if (output.isEmpty() || recipe.cookingTime() <= 0
                    || !Float.isFinite(recipe.experience()) || recipe.experience() < 0) {
                return Optional.empty();
            }
            return Optional.of(new CookingPlan(holder.id(), input.item(), output,
                    recipe.cookingTime(), recipe.experience()));
        });
    }
}
