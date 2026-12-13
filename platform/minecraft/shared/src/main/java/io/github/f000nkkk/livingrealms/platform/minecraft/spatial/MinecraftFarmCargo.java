package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Explicit field cleanup: ordinary unowned crop stacks only, no simulated output. */
final class MinecraftFarmCargo {
    private static final int SCAN_LIMIT = 16;
    static final double REACH_SQUARED = 2.25;
    record Drop(UUID id, ItemStack expected) {}
    private MinecraftFarmCargo() {}

    static boolean ordinary(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.WHEAT) || stack.is(Items.WHEAT_SEEDS))
                && stack.getComponentsPatch().isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    private static boolean eligible(ItemEntity item, MinecraftStarterWoodSurvey survey, Cuboid field) {
        var p = item.blockPosition();
        return item.isAlive() && !item.isPassenger() && item.getOwner() == null && item.onGround()
                && p.getY() >= (long) field.min().y() - 1 && p.getY() <= field.max().y()
                && field.contains(new BlockPoint(p.getX(), field.min().y(), p.getZ()))
                && ordinary(item.getItem()) && survey.allowedItem(item);
    }

    static List<Drop> nearby(ServerPlayer owner, Cuboid field, Cuboid territory, BlockPoint stance) {
        var survey = new MinecraftStarterWoodSurvey(owner, territory);
        var center = new Vec3(stance.x() + .5, stance.y(), stance.z() + .5);
        var items = new ArrayList<ItemEntity>(SCAN_LIMIT);
        owner.level().getEntities(EntityTypeTest.forClass(ItemEntity.class),
                new AABB(center.x() - 1.5, center.y() - 1.5, center.z() - 1.5,
                        center.x() + 1.5, center.y() + 1.5, center.z() + 1.5),
                item -> eligible(item, survey, field) && item.distanceToSqr(center) <= REACH_SQUARED,
                items, SCAN_LIMIT);
        return items.stream().sorted(java.util.Comparator.comparing(ItemEntity::getUUID))
                .map(item -> new Drop(item.getUUID(), item.getItem().copy())).toList();
    }

    static ItemEntity current(ServerPlayer owner, Cuboid field, Cuboid territory, Drop drop) {
        if (!(owner.level().getEntityInAnyDimension(drop.id()) instanceof ItemEntity item)
                || item.level() != owner.level() || !eligible(item, new MinecraftStarterWoodSurvey(owner, territory), field)
                || !ItemStack.matches(item.getItem(), drop.expected())) return null;
        return item;
    }

    static boolean pickup(Container carrier, ItemEntity item) {
        return carrier.getItem(0).isEmpty() && ordinary(item.getItem())
                && HopperBlockEntity.addItem(carrier, item);
    }

    static boolean room(Container stock, ItemStack expected) {
        if (stock == null || !ordinary(expected)) return false;
        int remaining = expected.getCount();
        for (int i = 0; i < stock.getContainerSize(); i++) {
            var stack = stock.getItem(i);
            if (stack.isEmpty()) remaining -= expected.getMaxStackSize();
            else if (stack.is(expected.getItem()) && stack.getComponentsPatch().isEmpty()) {
                remaining -= Math.max(0, stack.getMaxStackSize() - stack.getCount());
            }
            if (remaining <= 0) return true;
        }
        return false;
    }
}
