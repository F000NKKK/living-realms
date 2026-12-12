package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.StarterTimberDrop;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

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
        return MinecraftWorkTools.best(barrel, tool -> {
            if (!tool.is(holder -> holder.is(ItemTags.PICKAXES)) || !tool.isCorrectToolForDrops(target)
                    || !plainDurableTool(tool, new ItemStack(tool.getItem()))) return null;
            int remaining = tool.getMaxDamage() - tool.getDamageValue();
            // Derive harvest grade from the tool's real data, rather than its registry name.
            int capability = tool.isCorrectToolForDrops(Blocks.OBSIDIAN.defaultBlockState()) ? 3
                    : tool.isCorrectToolForDrops(Blocks.GOLD_ORE.defaultBlockState()) ? 2
                    : tool.isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState()) ? 1 : 0;
            return new MinecraftWorkTools.Fit(capability, tool.getDestroySpeed(target), remaining);
        }).map(pick -> new Order(target, drop, pick));
    }

    static boolean plainDurableTool(ItemStack tool, ItemStack plain) {
        if (tool.getCount() != 1 || !tool.isDamageableItem()
                || tool.getDamageValue() >= tool.getMaxDamage()) return false;
        var expected = plain.copy();
        expected.setDamageValue(tool.getDamageValue());
        return ItemStack.matches(expected, tool);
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

    static boolean singleDrop(ItemEntity item, Item drop) {
        var stack = item.getItem();
        return item.isAlive() && !item.isPassenger() && item.getOwner() == null && stack.is(drop)
                && stack.getCount() == 1 && stack.getComponentsPatch().isEmpty();
    }

    static Option<ItemEntity> mine(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target,
            BarrelBlockEntity barrel, Order order, CitizenEntity worker) {
        var world = owner.level();
        if (!world.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !MinecraftStarterWoodSurvey.dropsEnabled(owner) || !order.target().equals(visibleRock(owner, territory, stock, target))
                || !current(barrel, order)) return none();
        var pos = new BlockPos(target.x(), target.y(), target.z());
        var state = world.getBlockState(pos);
        var tool = barrel.getItem(order.pick().index());
        if (!state.equals(order.target()) || !tool.isCorrectToolForDrops(state)) return none();
        var stacks = Block.getDrops(state, world, pos, null, worker, tool);
        if (stacks.size() != 1 || !stacks.getFirst().is(order.drop())
                || stacks.getFirst().getCount() != 1 || !stacks.getFirst().getComponentsPatch().isEmpty()) return none();
        var item = new ItemEntity(world, worker.getX(), worker.getY() + .55, worker.getZ(), stacks.getFirst());
        if (!(item instanceof StarterTimberDrop held)) return none();
        held.livingRealms$hold(true);
        item.setDefaultPickUpDelay();
        if (!world.addFreshEntity(item)) return none();
        // Keep the provisional native drop only if the one observed block was removed.
        if (!current(barrel, order) || !world.getBlockState(pos).equals(state) || !world.destroyBlock(pos, false, worker)) {
            item.discard();
            return none();
        }
        tool.hurtAndBreak(1, world, null, ignored -> { });
        barrel.setChanged();
        return some(item);
    }

    static boolean deposit(BarrelBlockEntity barrel, ItemEntity item, Item drop) {
        return room(barrel, drop) && singleDrop(item, drop)
                && item instanceof StarterTimberDrop held && held.livingRealms$isHeld()
                && HopperBlockEntity.addItem(barrel, item);
    }
}
