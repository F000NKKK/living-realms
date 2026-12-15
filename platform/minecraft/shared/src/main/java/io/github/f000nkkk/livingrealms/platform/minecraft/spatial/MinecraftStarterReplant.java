package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Cell;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Live planting admission; vanilla owns growth and consumes the carried item. */
final class MinecraftStarterReplant {
    record Seed(int index, ItemStack expected) {}
    record Site(BlockPoint root, BlockPoint stance) {}

    private MinecraftStarterReplant() {}

    static boolean site(Site site, Cuboid grove, StarterWoodSearch.Terrain terrain) {
        var root = site.root();
        var stance = site.stance();
        return stance.y() == root.y()
                && Math.abs((long) stance.x() - root.x()) + Math.abs((long) stance.z() - root.z()) == 1
                && rootAvailable(root, grove, terrain);
    }

    /** Reject existing trees, saplings (non-air), adjacent obstructions and unknown terrain.
     * The bounded starter grove currently has one candidate soil layer. */
    static boolean rootAvailable(BlockPoint root, Cuboid grove, StarterWoodSearch.Terrain terrain) {
        if (!StarterWoodSearch.roots(grove).contains(root)
                || terrain.read(new BlockPoint(root.x(), root.y() - 1, root.z())) != Cell.ROOT_SOIL) return false;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (terrain.read(new BlockPoint(root.x() + dx, root.y(), root.z() + dz)) != Cell.AIR) return false;
            }
        }
        return terrain.read(new BlockPoint(root.x(), root.y() + 1, root.z())) == Cell.AIR
                && terrain.read(new BlockPoint(root.x(), root.y() + 2, root.z())) == Cell.AIR;
    }

    static Optional<Seed> reserve(Container barrel) {
        if (barrel == null) return Optional.empty();
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var stack = barrel.getItem(i);
            if (!stack.isEmpty() && stack.is(Items.OAK_SAPLING) && stack.getComponentsPatch().isEmpty()) {
                return Optional.of(new Seed(i, stack.copy()));
            }
        }
        return Optional.empty();
    }

    static boolean pickup(Container barrel, Seed seed, Container cargo) {
        return seed.expected().is(Items.OAK_SAPLING) && seed.expected().getComponentsPatch().isEmpty()
                && MinecraftWorkCargo.pickup(barrel, seed.index(), seed.expected(), 1, cargo);
    }

    static boolean carried(Container cargo) {
        return MinecraftWorkCargo.ordinary(cargo.getItem(0), Items.OAK_SAPLING, 1);
    }

    /** Caller verifies exact live grove authorization, terrain, and resident arrival. */
    static boolean plant(ServerPlayer owner, Site site, Container cargo) {
        var world = owner.level();
        if (!world.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild() || !carried(cargo)) return false;
        var root = site.root();
        var target = new BlockPos(root.x(), root.y(), root.z());
        var chunk = world.getChunkSource().getChunkNow(Math.floorDiv(root.x(), 16), Math.floorDiv(root.z(), 16));
        if (chunk == null || !world.getWorldBorder().isWithinBounds(target) || !world.mayInteract(owner, target)
                || !chunk.getBlockState(target).isAir()) return false;
        var stack = cargo.getItem(0);
        if (!(stack.getItem() instanceof BlockItem seed) || seed.getBlock() != Blocks.OAK_SAPLING) return false;
        var context = new SeedUse(world, stack, target);
        if (!context.getClickedPos().equals(target)) return false;
        try {
            var result = seed.place(context);
            return result.consumesAction() && world.getBlockState(target).is(Blocks.OAK_SAPLING) && stack.isEmpty();
        } finally {
            if (stack.isEmpty()) cargo.setItem(0, ItemStack.EMPTY);
            else cargo.setChanged();
        }
    }

    private static final class SeedUse extends BlockPlaceContext {
        SeedUse(ServerLevel world, ItemStack stack, BlockPos target) {
            super(world, null, InteractionHand.MAIN_HAND, stack,
                    new BlockHitResult(Vec3.atCenterOf(target).add(0, -.5, 0), Direction.UP, target.below(), false));
        }
    }
}
