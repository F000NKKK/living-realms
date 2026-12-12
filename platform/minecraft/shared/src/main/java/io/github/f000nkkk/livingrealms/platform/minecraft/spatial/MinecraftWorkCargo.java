package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.Vec3;

/** Owner-thread transfers of the one reserved work stack, shared by resource jobs. */
final class MinecraftWorkCargo {
    private MinecraftWorkCargo() {}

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
