package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Predicate;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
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
        if (!recipeOutput(stack) || !stack.getComponentsPatch().isEmpty()) return false;
        // Crop collection carries a complete native stack; only the legacy
        // mining and timber batches retain the five-item recovery limit.
        if (food(stack)) return true;
        if (stack.getCount() > 5) return false;
        return stack.is(net.minecraft.world.item.Items.OAK_LOG)
                || stack.is(net.minecraft.world.item.Items.COBBLESTONE)
                || stack.is(net.minecraft.world.item.Items.COAL)
                || stack.is(net.minecraft.world.item.Items.RAW_IRON)
                || stack.is(net.minecraft.world.item.Items.IRON_INGOT)
                || ordinary(stack, net.minecraft.world.item.Items.OAK_SAPLING, 1);
    }

    /** Generic product admission for recipe-driven production, independent of legacy job policy. */
    static boolean recipeOutput(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean recipeOutputRoom(Container stock, ItemStack output) {
        return recipeOutput(output) && hasRoom(stock, output);
    }

    /** Exact pickup for trusted Minecraft recipe outputs, preserving every native data component. */
    static boolean pickupRecipeOutput(Container stock, int index, ItemStack expected, int amount,
            Container carrier) {
        return pickupExact(stock, index, expected, amount, carrier, MinecraftWorkCargo::recipeOutput);
    }

    /** Exact single-slot pickup, shared by jobs that carry ordinary persisted resources.
     * Call only after owner-thread, source and physical arrival checks. */
    static boolean pickup(Container stock, int index, ItemStack expected, int amount, Container carrier) {
        return pickupExact(stock, index, expected, amount, carrier, MinecraftWorkCargo::recoverable);
    }

    private static boolean pickupExact(Container stock, int index, ItemStack expected, int amount,
            Container carrier, Predicate<ItemStack> accepts) {
        if (stock == null || carrier == null || stock == carrier || carrier.getContainerSize() != 1
                || !carrier.getItem(0).isEmpty() || index < 0 || index >= stock.getContainerSize()
                || amount <= 0 || expected == null || expected.isEmpty() || amount > expected.getCount()
                || expected.getCount() > expected.getMaxStackSize()
                || !ItemStack.matches(stock.getItem(index), expected)) return false;
        var held = expected.copyWithCount(amount);
        if (!accepts.test(held) || !carrier.canPlaceItem(0, held)
                || held.getCount() > carrier.getMaxStackSize(held)) return false;
        var remainder = expected.copy();
        remainder.shrink(amount);
        stock.setItem(index, remainder.isEmpty() ? ItemStack.EMPTY : remainder);
        stock.setChanged();
        carrier.setItem(0, held);
        return true;
    }

    static boolean room(Container stock, ItemStack held) {
        return recoverable(held) && hasRoom(stock, held);
    }

    private static boolean hasRoom(Container stock, ItemStack incoming) {
        if (stock == null) return false;
        int remaining = incoming.getCount();
        for (int i = 0; i < stock.getContainerSize(); i++) {
            remaining -= freeSpace(stock, i, stock.getItem(i), incoming);
            if (remaining <= 0) return true;
        }
        return false;
    }

    private static int freeSpace(Container stock, int index, ItemStack current, ItemStack incoming) {
        if (!stock.canPlaceItem(index, incoming)
                || (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, incoming))) return 0;
        int limit = Math.min(stock.getMaxStackSize(incoming), incoming.getMaxStackSize());
        return Math.max(0, limit - current.getCount());
    }

    /** Move only what fits, leaving any remainder in the worker's cargo. */
    static int deposit(Container carrier, Container stock) {
        if (carrier == null || stock == null || carrier == stock || carrier.getContainerSize() == 0) return 0;
        var held = carrier.getItem(0);
        if (held.isEmpty()) return 0;
        int count = held.getCount();
        int remaining = count;
        // Vanilla hopper insertion can consume the whole input even when the
        // destination's setItem clamps it. Bound each placement before debiting.
        for (int i = 0; i < stock.getContainerSize() && remaining > 0; i++) {
            var current = stock.getItem(i);
            int added = Math.min(remaining, freeSpace(stock, i, current, held));
            if (added == 0) continue;
            var exact = current.isEmpty() ? held : current;
            stock.setItem(i, exact.copyWithCount(current.getCount() + added));
            remaining -= added;
        }
        if (remaining != count) {
            carrier.setItem(0, remaining == 0 ? ItemStack.EMPTY : held.copyWithCount(remaining));
            stock.setChanged();
        }
        return count - remaining;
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
