package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.StarterFarm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Shared native crop catalog used by field observation, planting and saved cargo. */
public final class MinecraftFarmCrops {
    private MinecraftFarmCrops() {}

    public static Block block(StarterFarm.Crop crop) {
        return switch (crop) {
            case WHEAT -> Blocks.WHEAT;
            case CARROT -> Blocks.CARROTS;
            case POTATO -> Blocks.POTATOES;
            case BEETROOT -> Blocks.BEETROOTS;
        };
    }

    public static Item seed(StarterFarm.Crop crop) {
        return switch (crop) {
            case WHEAT -> Items.WHEAT_SEEDS;
            case CARROT -> Items.CARROT;
            case POTATO -> Items.POTATO;
            case BEETROOT -> Items.BEETROOT_SEEDS;
        };
    }

    public static boolean supported(Block block) {
        return block == Blocks.WHEAT || block == Blocks.CARROTS
                || block == Blocks.POTATOES || block == Blocks.BEETROOTS;
    }

    public static boolean cargo(ItemStack stack) {
        return !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize()
                && stack.getComponentsPatch().isEmpty()
                && (stack.is(Items.WHEAT) || stack.is(Items.WHEAT_SEEDS)
                || stack.is(Items.CARROT) || stack.is(Items.POTATO)
                || stack.is(Items.POISONOUS_POTATO) || stack.is(Items.BEETROOT)
                || stack.is(Items.BEETROOT_SEEDS));
    }
}
