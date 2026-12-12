package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** First workbench: an explicitly selected empty cell and its ordinary stock in one loaded chunk. */
final class MinecraftStarterWorkshop {
    private static final int CHUNK_BLOCKS = 16;

    record StockSlot(int index, ItemStack expected) {}

    private MinecraftStarterWorkshop() {}

    static boolean sameChunk(BlockPoint a, BlockPoint b) {
        return Math.floorDiv(a.x(), CHUNK_BLOCKS) == Math.floorDiv(b.x(), CHUNK_BLOCKS)
                && Math.floorDiv(a.z(), CHUNK_BLOCKS) == Math.floorDiv(b.z(), CHUNK_BLOCKS);
    }

    static boolean siteAvailable(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target) {
        var world = owner.level();
        var pos = at(target);
        var ground = pos.below();
        if (stock.equals(target) || !sameChunk(stock, target)
                || target.y() <= world.getMinY() || (long) target.y() >= (long) world.getMinY() + world.getHeight()
                || !territory.contains(target) || !territory.contains(new BlockPoint(target.x(), target.y() - 1, target.z()))
                || !world.getWorldBorder().isWithinBounds(pos) || !world.mayInteract(owner, pos)) return false;
        var chunk = world.getChunkSource().getChunkNow(Math.floorDiv(target.x(), CHUNK_BLOCKS),
                Math.floorDiv(target.z(), CHUNK_BLOCKS));
        return chunk != null && chunk.getBlockState(pos).isAir()
                && chunk.getBlockState(ground).isFaceSturdy(world, ground, Direction.UP)
                && world.getEntities((Entity) null, new AABB(pos), entity -> !entity.isRemoved()).isEmpty();
    }

    static boolean installed(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target) {
        var world = owner.level();
        var pos = at(target);
        if (!sameChunk(stock, target) || !territory.contains(target)
                || target.y() < world.getMinY() || (long) target.y() >= (long) world.getMinY() + world.getHeight()
                || !world.getWorldBorder().isWithinBounds(pos) || !world.mayInteract(owner, pos)) return false;
        var chunk = world.getChunkSource().getChunkNow(Math.floorDiv(target.x(), CHUNK_BLOCKS),
                Math.floorDiv(target.z(), CHUNK_BLOCKS));
        return chunk != null && chunk.getBlockState(pos).is(Blocks.CRAFTING_TABLE);
    }

    static Option<StockSlot> reserve(Container barrel) {
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var stack = barrel.getItem(i);
            if (stack.is(Items.CRAFTING_TABLE) && stack.getComponentsPatch().isEmpty()) {
                return some(new StockSlot(i, stack.copy()));
            }
        }
        return none();
    }

    static boolean stillInStock(Container barrel, StockSlot slot) {
        return barrel != null && ItemStack.matches(barrel.getItem(slot.index()), slot.expected());
    }

    static boolean place(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target,
            BarrelBlockEntity barrel, StockSlot slot) {
        var world = owner.level();
        if (!world.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !siteAvailable(owner, territory, stock, target) || !stillInStock(barrel, slot)) return false;
        var item = barrel.getItem(slot.index());
        if (!(item.getItem() instanceof BlockItem block) || block.getBlock() != Blocks.CRAFTING_TABLE) return false;
        var context = new WorkshopUse(world, item, at(target));
        // Vanilla consumes the borrowed barrel stack only on successful placement.
        // No resident inventory copy or replay, and the block and stack share a chunk.
        if (!context.getClickedPos().equals(at(target))) return false;
        var result = block.place(context);
        barrel.setChanged();
        return result.consumesAction() && world.getBlockState(at(target)).is(Blocks.CRAFTING_TABLE)
                && barrel.getItem(slot.index()).getCount() == slot.expected().getCount() - 1;
    }

    private static BlockPos at(BlockPoint p) {
        return new BlockPos(p.x(), p.y(), p.z());
    }

    private static final class WorkshopUse extends BlockPlaceContext {
        WorkshopUse(ServerLevel world, ItemStack stack, BlockPos target) {
            // Use the support's top face, with no synthetic player or creative-mode bypass.
            super(world, null, InteractionHand.MAIN_HAND, stack,
                    new BlockHitResult(Vec3.atCenterOf(target).add(0, -.5, 0), Direction.UP, target.below(), false));
        }
    }
}
