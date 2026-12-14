package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.StarterFarm;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.Container;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

final class MinecraftStarterSeeding {
    record SeedSlot(int index, ItemStack expected, StarterFarm.Crop crop) {}
    private MinecraftStarterSeeding() {}

    static java.util.Optional<SeedSlot> reserve(Container barrel, StarterFarm.Crop crop) {
        if (barrel == null) return java.util.Optional.empty();
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var stack = barrel.getItem(i);
            if (!stack.isEmpty() && stack.is(MinecraftFarmCrops.seed(crop)) && stack.getComponentsPatch().isEmpty()) {
                return java.util.Optional.of(new SeedSlot(i, stack.copy(), crop));
            }
        }
        return java.util.Optional.empty();
    }

    static boolean current(Container barrel, SeedSlot slot) {
        return barrel != null && slot.index() >= 0 && slot.index() < barrel.getContainerSize()
                && slot.expected().is(MinecraftFarmCrops.seed(slot.crop())) && !slot.expected().isEmpty()
                && slot.expected().getComponentsPatch().isEmpty()
                && ItemStack.matches(barrel.getItem(slot.index()), slot.expected());
    }

    static boolean pickup(Container barrel, SeedSlot slot, Container carrier) {
        return current(barrel, slot)
                && MinecraftWorkCargo.pickup(barrel, slot.index(), slot.expected(), 1, carrier);
    }

    static boolean carried(Container carrier, StarterFarm.Crop crop) {
        return MinecraftWorkCargo.ordinary(carrier.getItem(0), MinecraftFarmCrops.seed(crop), 1);
    }

    /** Vanilla placement consumes the physical carried seed, never a remote stock slot. */
    static boolean plant(ServerPlayer owner, Cuboid territory, Cuboid field, StarterFarm.Work work,
            BlockPoint stock, SeedSlot slot, Container carrier) {
        var world = owner.level();
        if (!world.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !MinecraftStarterWorkshop.sameChunk(stock, work.crop())
                || !MinecraftDemographicSupplyReader.plantingOffers(owner, field, territory, slot.crop()).contains(work)) return false;
        if (!carried(carrier, slot.crop())) return false;
        var stack = carrier.getItem(0);
        if (!(stack.getItem() instanceof BlockItem seed) || seed.getBlock() != MinecraftFarmCrops.block(slot.crop())) return false;
        var crop = work.crop();
        var target = new BlockPos(crop.x(), crop.y(), crop.z());
        var context = new SeedUse(world, stack, target);
        if (!context.getClickedPos().equals(target)) return false;
        try {
            var result = seed.place(context);
            return result.consumesAction() && world.getBlockState(target).is(MinecraftFarmCrops.block(slot.crop()))
                    && stack.isEmpty();
        } finally {
            // Vanilla mutates the borrowed stack directly; mark saved cargo dirty even on failure.
            if (stack.isEmpty()) carrier.setItem(0, ItemStack.EMPTY);
            else carrier.setChanged();
        }
    }

    private static final class SeedUse extends BlockPlaceContext {
        SeedUse(ServerLevel world, ItemStack stack, BlockPos target) {
            super(world, null, InteractionHand.MAIN_HAND, stack,
                    new BlockHitResult(Vec3.atCenterOf(target).add(0, -.5, 0), Direction.UP, target.below(), false));
        }
    }
}
