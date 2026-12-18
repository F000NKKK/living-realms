package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.Vec3;

/** Owner-thread transfers of the one reserved work stack, shared by resource jobs. */
public final class MinecraftWorkCargo {
    private MinecraftWorkCargo() {}

    /** Food recovery routes to the current authorized production stock. */
    static boolean food(ItemStack stack) {
        return MinecraftFarmCrops.cargo(stack)
                || ordinary(stack, net.minecraft.world.item.Items.BREAD, 1);
    }

    /** Existing resource-job recovery policy; deliberately narrower than recipe-output transport. */
    public static boolean recoverable(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.getComponentsPatch().isEmpty()
                || stack.getCount() > 5) return false;
        return food(stack) || stack.is(net.minecraft.world.item.Items.OAK_LOG)
                || stack.is(net.minecraft.world.item.Items.COBBLESTONE)
                || stack.is(net.minecraft.world.item.Items.COAL)
                || stack.is(net.minecraft.world.item.Items.RAW_IRON)
                || stack.is(net.minecraft.world.item.Items.IRON_INGOT)
                || ordinary(stack, net.minecraft.world.item.Items.OAK_SAPLING, 1);
    }

    /** Generic unmodified product admission for recipe-driven production, independent of legacy job policy. */
    static boolean recipeOutput(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean recipeOutputRoom(Container stock, ItemStack output) {
        if (stock == null || !recipeOutput(output)) return false;
        int remaining = output.getCount();
        for (int i = 0; i < stock.getContainerSize(); i++) {
            if (!stock.canPlaceItem(i, output)) continue;
            var present = stock.getItem(i);
            if (present.isEmpty()) {
                remaining -= Math.min(stock.getMaxStackSize(), output.getMaxStackSize());
            } else if (ItemStack.isSameItemSameComponents(present, output)) {
                int limit = Math.min(stock.getMaxStackSize(),
                        Math.min(present.getMaxStackSize(), output.getMaxStackSize()));
                remaining -= Math.max(0, limit - present.getCount());
            }
            if (remaining <= 0) return true;
        }
        return false;
    }

    /** Exact pickup for trusted Minecraft recipe outputs, preserving every native data component. */
    static boolean pickupRecipeOutput(Container stock, int index, ItemStack expected, int amount,
            Container carrier) {
        if (stock == null || carrier == null || stock == carrier || carrier.getContainerSize() != 1
                || !carrier.getItem(0).isEmpty() || index < 0 || index >= stock.getContainerSize()
                || amount <= 0 || expected == null || expected.isEmpty() || amount > expected.getCount()
                || expected.getCount() > expected.getMaxStackSize()
                || !ItemStack.matches(stock.getItem(index), expected)) return false;
        var held = expected.copyWithCount(amount);
        if (!recipeOutput(held)) return false;
        var remainder = expected.copy();
        remainder.shrink(amount);
        stock.setItem(index, remainder.isEmpty() ? ItemStack.EMPTY : remainder);
        stock.setChanged();
        carrier.setItem(0, held);
        return true;
    }

    /** Exact single-slot pickup, shared by jobs that carry ordinary persisted resources.
     * Call only after owner-thread, source and physical arrival checks. */
    static boolean pickup(Container stock, int index, ItemStack expected, int amount, Container carrier) {
        if (stock == null || carrier == null || stock == carrier || carrier.getContainerSize() != 1
                || !carrier.getItem(0).isEmpty() || index < 0 || index >= stock.getContainerSize()
                || amount <= 0 || expected.isEmpty() || amount > expected.getCount()
                || expected.getCount() > expected.getMaxStackSize()
                || !ItemStack.matches(stock.getItem(index), expected)) return false;
        var held = expected.copyWithCount(amount);
        if (!recoverable(held)) return false;
        var remainder = expected.copy();
        remainder.shrink(amount);
        stock.setItem(index, remainder.isEmpty() ? ItemStack.EMPTY : remainder);
        stock.setChanged();
        carrier.setItem(0, held);
        return true;
    }

    static boolean room(Container stock, ItemStack held) {
        if (stock == null || !recoverable(held)) return false;
        int remaining = held.getCount();
        for (int i = 0; i < stock.getContainerSize(); i++) {
            if (!stock.canPlaceItem(i, held)) continue;
            var current = stock.getItem(i);
            if (current.isEmpty()) {
                remaining -= Math.min(held.getMaxStackSize(), stock.getMaxStackSize());
            } else if (ItemStack.isSameItemSameComponents(current, held)) {
                int limit = Math.min(current.getMaxStackSize(), stock.getMaxStackSize());
                remaining -= Math.max(0, limit - current.getCount());
            }
            if (remaining <= 0) return true;
        }
        return false;
    }

    static int deposit(Container carrier, Container stock) {
        var held = carrier.getItem(0);
        if (held.isEmpty()) return 0;
        int count = held.getCount();
        var remaining = HopperBlockEntity.addItem(carrier, stock, held, null);
        carrier.setItem(0, remaining);
        return count - remaining.getCount();
    }

    /** Do not clear the slot when the world rejects the returned item. */
    static void release(Container carrier, ServerLevel world, Vec3 origin) {
        var held = carrier.getItem(0);
        if (held.isEmpty()) return;
        var loose = new ItemEntity(world, origin.x(), origin.y(), origin.z(), held.copy());
        loose.setDefaultPickUpDelay();
        if (world.addFreshEntity(loose)) carrier.setItem(0, ItemStack.EMPTY);
    }

    static boolean ordinary(ItemStack stack, net.minecraft.world.item.Item item, int count) {
        return stack.is(item) && stack.getCount() == count && stack.getComponentsPatch().isEmpty();
    }
}
