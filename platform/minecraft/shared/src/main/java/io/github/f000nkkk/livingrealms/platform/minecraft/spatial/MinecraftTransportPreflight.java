package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportDispatch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/**
 * Native read-only transport proposal. No ServerPlayer, chunk tickets, inventory
 * reservation or route publication. The owner must independently authenticate
 * scope, exact designated endpoints, current resident and external protections.
 */
final class MinecraftTransportPreflight {
    private static final int CHUNK_BLOCKS = 16;
    private static final int BARREL_SLOTS = 27;

    private MinecraftTransportPreflight() {}

    static Optional<CitizenTransportDispatch.Proposal> inspect(ServerLevel level,
            CitizenTransportOrders orders, CitizenTransportOrders.Ticket queued, Cuboid territory,
            CitizenPosition.State worker, long day, boolean busy, ItemStack sample,
            BlockPoint sourceBerth, BlockPoint destinationBerth, Set<BlockPoint> occupied,
            BooleanSupplier current, Predicate<BlockPoint> allowed, MemoryBudget memory) {
        if (!level.getServer().isSameThread() || !current.getAsBoolean() || busy
                || queued == null || queued.phase() != CitizenTransportOrders.Phase.QUEUED
                || orders.current(queued.order().id()).orElse(null) != queued || !ordinarySample(sample)) {
            return Optional.empty();
        }
        var order = queued.order();
        var key = BuiltInRegistries.ITEM.getKey(sample.getItem());
        if (key == null || !order.resource().toString().equals(key.toString())
                || !order.dimension().toString().equals(level.dimension().identifier().toString())
                || !worker.identity().settlement().equals(order.settlement())) {
            return Optional.empty();
        }
        var id = worker.identity().citizen();
        var rest = worker.rest().toOptional().orElse(null);
        if (rest == null || rest.offset() != 0
                || !(level.getEntityInAnyDimension(id) instanceof CitizenEntity resident)
                || resident.level() != level || !resident.isAlive() || resident.isRemoved()
                || !resident.belongsToProjection(order.settlement())
                || !MinecraftCitizenProjection.atFeet(resident, rest.feet())) {
            return Optional.empty();
        }
        var source = barrel(level, territory, order.source(), allowed);
        var destination = barrel(level, territory, order.destination(), allowed);
        if (source == null || destination == null || source == destination) {
            return Optional.empty();
        }
        var probe = MinecraftCitizenPathProbe.forTransport(level, territory, current, allowed, occupied);
        if (probe.standing(rest.point()) != CitizenPathSearch.Edge.PASSABLE
                || probe.standing(sourceBerth) != CitizenPathSearch.Edge.PASSABLE
                || probe.standing(destinationBerth) != CitizenPathSearch.Edge.PASSABLE) {
            return Optional.empty();
        }
        var capacity = capacity(source, destination, sample, resident.transportRoom(sample));
        return capacity.flatMap(counts -> CitizenTransportDispatch.inspect(orders, queued, territory,
                worker, day, busy, sourceBerth, destinationBerth, counts, memory, probe, probe)
                .ok().toOptional());
    }

    private static BarrelBlockEntity barrel(ServerLevel level, Cuboid territory, BlockPoint point,
            Predicate<BlockPoint> allowed) {
        var pos = new BlockPos(point.x(), point.y(), point.z());
        if (!territory.contains(point) || point.y() < level.getMinY()
                || (long) point.y() >= (long) level.getMinY() + level.getHeight()
                || !level.getWorldBorder().isWithinBounds(pos) || !allowed.test(point)) {
            return null;
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), CHUNK_BLOCKS),
                Math.floorDiv(point.z(), CHUNK_BLOCKS));
        return chunk == null ? null : MinecraftShelterPlacementProbe.ordinaryBarrel(chunk, pos, level);
    }

    static Optional<CitizenTransportDispatch.Capacity> capacity(Container source, Container destination,
            ItemStack sample, int carrierRoom) {
        if (source == destination || source.getContainerSize() != BARREL_SLOTS
                || destination.getContainerSize() != BARREL_SLOTS || !ordinarySample(sample) || carrierRoom < 0) {
            return Optional.empty();
        }
        int available = 0;
        int room = 0;
        int limit = Math.min(destination.getMaxStackSize(), sample.getMaxStackSize());
        for (int i = 0; i < BARREL_SLOTS; i++) {
            var from = source.getItem(i);
            var to = destination.getItem(i);
            if (!validStack(from) || !validStack(to)) return Optional.empty();
            if (sameOrdinary(from, sample)) available += from.getCount();
            if ((to.isEmpty() || sameOrdinary(to, sample)) && destination.canPlaceItem(i, sample)) {
                room += Math.max(0, limit - to.getCount());
            }
        }
        return Optional.of(new CitizenTransportDispatch.Capacity(available, room, carrierRoom));
    }

    private static boolean validStack(ItemStack stack) {
        return stack.isEmpty() || (stack.getCount() > 0 && stack.getCount() <= stack.getMaxStackSize());
    }

    private static boolean ordinarySample(ItemStack sample) {
        return !sample.isEmpty() && sample.getCount() <= sample.getMaxStackSize()
                && sample.getComponentsPatch().isEmpty();
    }

    private static boolean sameOrdinary(ItemStack stack, ItemStack sample) {
        return !stack.isEmpty() && stack.is(sample.getItem()) && stack.getComponentsPatch().isEmpty();
    }
}
