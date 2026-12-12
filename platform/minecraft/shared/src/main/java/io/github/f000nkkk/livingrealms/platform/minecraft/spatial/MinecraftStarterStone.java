package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** One marked rock, one reserved pickaxe and one physical native drop. */
final class MinecraftStarterStone {
    record Order(BlockState target, Item drop, MinecraftWorkTools.Slot pick) {}

    private MinecraftStarterStone() {}

    static Item dropFor(BlockState state) {
        if (state.is(Blocks.STONE)) return Items.COBBLESTONE;
        if (state.is(Blocks.COAL_ORE) || state.is(Blocks.DEEPSLATE_COAL_ORE)) return Items.COAL;
        if (state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE)) return Items.RAW_IRON;
        return null;
    }

    static BlockState visibleRock(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target) {
        var world = owner.level();
        return target.y() >= world.getMinY() && target.y() <= world.getMaxY()
                && MinecraftStarterWorkshop.sameChunk(stock, target)
                ? new MinecraftStarterWoodSurvey(owner, territory).rock(target) : null;
    }

    static Option<Order> reserve(Container barrel, BlockState target) {
        if (target == null) return none();
        var drop = dropFor(target);
        if (drop == null || !room(barrel, drop)) return none();
        return MinecraftWorkTools.forBlock(barrel, target, 1)
                .map(pick -> new Order(target, drop, pick));
    }

    private static boolean room(Container stock, Item drop) {
        if (stock == null) return false;
        for (int i = 0; i < stock.getContainerSize(); i++) {
            var stack = stock.getItem(i);
            if (stack.isEmpty() || (stack.is(drop) && stack.getComponentsPatch().isEmpty()
                    && stack.getCount() < stack.getMaxStackSize())) return true;
        }
        return false;
    }

    static boolean current(Container box, Order order) {
        return room(box, order.drop()) && order.pick().matches(box);
    }

    static boolean mine(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target,
            BarrelBlockEntity barrel, Order order, CitizenEntity worker) {
        var world = owner.level();
        if (!world.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !MinecraftStarterWoodSurvey.dropsEnabled(owner) || !order.target().equals(visibleRock(owner, territory, stock, target))
                || !current(barrel, order) || !worker.workCargo().getItem(0).isEmpty()) return false;
        var pos = new BlockPos(target.x(), target.y(), target.z());
        var state = world.getBlockState(pos);
        var tool = barrel.getItem(order.pick().index());
        if (!state.equals(order.target()) || !tool.isCorrectToolForDrops(state)) return false;
        var stacks = Block.getDrops(state, world, pos, null, worker, tool);
        if (stacks.size() != 1 || !MinecraftWorkCargo.ordinary(stacks.getFirst(), order.drop(), 1)
                || !current(barrel, order) || !world.getBlockState(pos).equals(state)
                || !world.destroyBlock(pos, false, worker)) return false;
        // Keep the native loot as an inventory stack; do not generate a moving world entity.
        worker.workCargo().setItem(0, stacks.getFirst());
        tool.hurtAndBreak(1, world, null, ignored -> { });
        barrel.setChanged();
        return true;
    }

    static boolean deposit(BarrelBlockEntity barrel, Container carrier, Item drop) {
        return room(barrel, drop) && MinecraftWorkCargo.ordinary(carrier.getItem(0), drop, 1)
                && MinecraftWorkCargo.deposit(carrier, barrel) == 1;
    }
}
