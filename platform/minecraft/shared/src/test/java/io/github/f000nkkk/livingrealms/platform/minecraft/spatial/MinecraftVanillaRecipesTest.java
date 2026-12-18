package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.BrewingInput;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftVanillaRecipesTest {
    private static ItemStack stack(net.minecraft.world.item.Item item, int count) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void genericLookupDelegatesNativeInputToTheProvidedRecipeAccess() {
        var input = new SingleRecipeInput(new ItemStack(Items.OAK_LOG));
        var queried = new AtomicBoolean();
        Optional<RecipeHolder<SmeltingRecipe>> result = MinecraftVanillaRecipes.find(input, candidate -> {
            queried.set(candidate == input);
            return Optional.empty();
        });

        assertTrue(queried.get());
        assertTrue(result.isEmpty());
    }

    @Test
    void genericLookupRejectsMissingInputsAndResolverWithoutCallingIt() {
        var queried = new AtomicBoolean();
        var resolver = (java.util.function.Function<SingleRecipeInput,
                Optional<RecipeHolder<SmeltingRecipe>>>) candidate -> {
                    queried.set(true);
                    return Optional.empty();
                };

        assertTrue(MinecraftVanillaRecipes.find((SingleRecipeInput) null, resolver).isEmpty());
        assertTrue(MinecraftVanillaRecipes.find(new SingleRecipeInput(ItemStack.EMPTY), resolver).isEmpty());
        assertTrue(MinecraftVanillaRecipes.find(new SingleRecipeInput(new ItemStack(Items.OAK_LOG)), null).isEmpty());
        assertFalse(queried.get());
    }

    @Test
    void worldLookupsFailClosedWithoutAWorldAndDoNotInventRecipes() {
        var input = new SingleRecipeInput(new ItemStack(Items.RAW_IRON));
        assertTrue(MinecraftVanillaRecipes.find(null, RecipeType.SMELTING, input).isEmpty());

        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Identifier.withDefaultNamespace("minecraft_test_missing"));
        assertTrue(MinecraftVanillaRecipes.byKey(null, key).isEmpty());
        assertTrue(MinecraftVanillaRecipes.byKey(null, null).isEmpty());
        assertTrue(MinecraftVanillaRecipes.crafting(null,
                CraftingInput.of(1, 1, java.util.List.of(new ItemStack(Items.OAK_LOG))),
                Items.OAK_PLANKS, 4).isEmpty());
        assertTrue(MinecraftVanillaRecipes.crafting(null,
                CraftingInput.of(1, 1, java.util.List.of(new ItemStack(Items.OAK_LOG))),
                Items.OAK_PLANKS, 0).isEmpty());
        assertTrue(MinecraftVanillaRecipes.crafting(null, null, Items.OAK_PLANKS, 4).isEmpty());
        assertTrue(MinecraftVanillaRecipes.cooking(null, RecipeType.SMELTING,
                new ItemStack(Items.RAW_IRON)).isEmpty());
        assertTrue(MinecraftVanillaRecipes.cooking(null, RecipeType.SMELTING, ItemStack.EMPTY).isEmpty());
        assertTrue(MinecraftVanillaRecipes.cooking(null, RecipeType.SMELTING, null).isEmpty());
        var plan = new MinecraftVanillaRecipes.CookingPlan(key, new ItemStack(Items.RAW_IRON),
                new ItemStack(Items.IRON_INGOT), 200, 0.7f);
        assertFalse(MinecraftVanillaRecipes.current(null, RecipeType.SMELTING,
                new ItemStack(Items.RAW_IRON), plan));
        assertFalse(MinecraftVanillaRecipes.current(null, RecipeType.BLASTING,
                new ItemStack(Items.RAW_IRON), plan));
        assertFalse(MinecraftVanillaRecipes.current(null, RecipeType.SMELTING,
                new ItemStack(Items.RAW_IRON), null));
    }

    @Test
    void nativeRecipeTypesAndInputShapesShareTheSameLookupContract() {
        var single = new SingleRecipeInput(new ItemStack(Items.RAW_IRON));
        assertTrue(MinecraftVanillaRecipes.find(null, RecipeType.CRAFTING,
                CraftingInput.of(1, 1, java.util.List.of(new ItemStack(Items.OAK_LOG)))).isEmpty());
        assertTrue(MinecraftVanillaRecipes.find(null, RecipeType.STONECUTTING, single).isEmpty());
        assertTrue(MinecraftVanillaRecipes.find(null, RecipeType.SMITHING,
                new SmithingRecipeInput(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)).isEmpty());
        assertTrue(MinecraftVanillaRecipes.find(null, RecipeType.BREWING,
                new BrewingInput(new ItemStack(Items.POTION), new ItemStack(Items.NETHER_WART))).isEmpty());

        assertTrue(MinecraftVanillaRecipes.cooking(null, RecipeType.BLASTING, single.item()).isEmpty());
        assertTrue(MinecraftVanillaRecipes.cooking(null, RecipeType.SMOKING, single.item()).isEmpty());
        assertTrue(MinecraftVanillaRecipes.cooking(null, RecipeType.CAMPFIRE_COOKING, single.item()).isEmpty());
    }

    @Test
    void cookingPlanOwnsDefensiveInputAndOutputSnapshots() {
        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Identifier.withDefaultNamespace("minecraft_test_smelting"));
        var input = new ItemStack(Items.RAW_IRON);
        var output = new ItemStack(Items.IRON_INGOT);
        var plan = new MinecraftVanillaRecipes.CookingPlan(key, input, output, 200, 0.7f);

        input.setCount(4);
        output.setCount(5);
        assertEquals(1, plan.input().getCount());
        assertEquals(1, plan.output().getCount());

        var returned = plan.output();
        returned.setCount(9);
        assertEquals(1, plan.output().getCount());
        assertEquals(200, plan.cookingTime());
        assertEquals(0.7f, plan.experience());
        assertEquals(key, plan.recipe());
    }
}
