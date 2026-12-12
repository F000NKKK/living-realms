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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** One authorized exposed stone block, one eligible plain pickaxe and one physical vanilla drop. */
final class MinecraftStarterStone {
    record PickSlot(int index, ItemStack expected) {}

    private MinecraftStarterStone() {}

    static boolean visibleStone(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target) {
        var world = owner.level();
        return target.y() >= world.getMinY() && target.y() <= world.getMaxY()
                && MinecraftStarterWorkshop.sameChunk(stock, target)
                && new MinecraftStarterWoodSurvey(owner, territory).rock(target);
    }

    static Option<PickSlot> reserve(Container barrel) {
        return reserve(barrel, new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.WOODEN_PICKAXE));
    }

    static Option<PickSlot> reserve(Container barrel, ItemStack plainStone, ItemStack plainWood) {
        if (!room(barrel)) return none();
        return findTool(barrel, plainStone, Items.STONE_PICKAXE)
                .orElse(() -> findTool(barrel, plainWood, Items.WOODEN_PICKAXE));
    }

    private static Option<PickSlot> findTool(Container barrel, ItemStack plain, Item tier) {
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var tool = barrel.getItem(i);
            if (!tool.is(tier) || tool.getCount() != 1
                    || tool.getDamageValue() >= tool.getMaxDamage()) continue;
            var expected = plain.copy();
            expected.setDamageValue(tool.getDamageValue());
            if (ItemStack.matches(expected, tool)) return some(new PickSlot(i, tool.copy()));
        }
        return none();
    }

    static CitizenEntity.WorkProp workProp(PickSlot pick) {
        return pick.expected().is(Items.STONE_PICKAXE) ? CitizenEntity.WorkProp.STONE_PICKAXE
                : CitizenEntity.WorkProp.WOODEN_PICKAXE;
    }

    private static boolean room(Container stock) {
        if (stock == null) return false;
        for (int i = 0; i < stock.getContainerSize(); i++) {
            var stack = stock.getItem(i);
            if (stack.isEmpty() || (stack.is(Items.COBBLESTONE) && stack.getComponentsPatch().isEmpty()
                    && stack.getCount() < stack.getMaxStackSize())) return true;
        }
        return false;
    }

    static boolean current(Container box, PickSlot slot) {
        return room(box) && ItemStack.matches(box.getItem(slot.index()), slot.expected());
    }

    static boolean singleCobble(ItemEntity item) {
        var stack = item.getItem();
        return item.isAlive() && !item.isPassenger() && item.getOwner() == null && stack.is(Items.COBBLESTONE)
                && stack.getCount() == 1 && stack.getComponentsPatch().isEmpty();
    }

    static Option<ItemEntity> mine(ServerPlayer owner, Cuboid territory, BlockPoint stock, BlockPoint target,
            BarrelBlockEntity barrel, PickSlot slot, CitizenEntity worker) {
        var world = owner.level();
        if (!world.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !MinecraftStarterWoodSurvey.dropsEnabled(owner) || !visibleStone(owner, territory, stock, target)
                || !current(barrel, slot)) return none();
        var pos = new BlockPos(target.x(), target.y(), target.z());
        var state = world.getBlockState(pos);
        var tool = barrel.getItem(slot.index());
        if (!state.is(Blocks.STONE) || !tool.isCorrectToolForDrops(state)) return none();
        var stacks = Block.getDrops(state, world, pos, null, worker, tool);
        if (stacks.size() != 1 || !stacks.getFirst().is(Items.COBBLESTONE)
                || stacks.getFirst().getCount() != 1 || !stacks.getFirst().getComponentsPatch().isEmpty()) return none();
        var item = new ItemEntity(world, worker.getX(), worker.getY() + .55, worker.getZ(), stacks.getFirst());
        if (!(item instanceof StarterTimberDrop held)) return none();
        held.livingRealms$hold(true);
        item.setDefaultPickUpDelay();
        if (!world.addFreshEntity(item)) return none();
        // Keep the provisional native drop only if the one observed stone was removed.
        if (!current(barrel, slot) || !world.getBlockState(pos).equals(state) || !world.destroyBlock(pos, false, worker)) {
            item.discard();
            return none();
        }
        tool.hurtAndBreak(1, world, null, ignored -> { });
        barrel.setChanged();
        return some(item);
    }

    static boolean deposit(BarrelBlockEntity barrel, ItemEntity item) {
        return room(barrel) && singleCobble(item)
                && item instanceof StarterTimberDrop held && held.livingRealms$isHeld()
                && HopperBlockEntity.addItem(barrel, item);
    }
}
