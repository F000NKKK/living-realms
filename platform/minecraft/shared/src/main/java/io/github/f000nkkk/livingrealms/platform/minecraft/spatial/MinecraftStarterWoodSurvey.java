package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Cell;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.StarterTimberDrop;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Loaded, permitted observations only. Never materializes a pending container. */
final class MinecraftStarterWoodSurvey {
    static final int TARGET_LOGS = 2 * StarterWoodSearch.MIN_TRUNK;
    record FellingReceipt(int logs, List<UUID> looseLogs) {}

    private final ServerPlayer owner;
    private final Cuboid territory;

    MinecraftStarterWoodSurvey(ServerPlayer owner, Cuboid territory) {
        this.owner = owner;
        this.territory = territory;
    }

    Cell terrain(BlockPoint point) {
        var pos = pos(point);
        var level = owner.level();
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16), Math.floorDiv(point.z(), 16));
        if (chunk == null) return Cell.UNAVAILABLE;
        if (!allowed(point, pos)) return Cell.BLOCKED;
        var state = chunk.getBlockState(pos);
        if (state.isAir()) return Cell.AIR;
        if (!state.getFluidState().isEmpty()) return Cell.BLOCKED;
        if (state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK)) return Cell.ROOT_SOIL;
        if (state.is(Blocks.OAK_LOG) && state.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y) return Cell.OAK_TRUNK;
        if (state.is(Blocks.OAK_LEAVES) && !state.getValue(BlockStateProperties.PERSISTENT)) return Cell.NATURAL_OAK_LEAVES;
        return state.isCollisionShapeFullBlock(level, pos) ? Cell.SOLID : Cell.BLOCKED;
    }

    Option<StarterWoodSearch.Stock> stock(BlockPoint point) {
        var barrel = barrel(point);
        if (barrel == null) return none();
        int max = new ItemStack(Items.OAK_LOG).getMaxStackSize();
        int logs = 0;
        int space = 0;
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var stack = barrel.getItem(i);
            if (stack.isEmpty()) space += max;
            else if (stack.is(Items.OAK_LOG) && stack.getComponentsPatch().isEmpty()) {
                logs += stack.getCount();
                space += Math.max(0, max - stack.getCount());
            }
        }
        return some(new StarterWoodSearch.Stock(point, logs, space));
    }

    BarrelBlockEntity barrel(BlockPoint point) {
        var world = owner.level();
        var nativePoint = pos(point);
        var chunk = world.getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16), Math.floorDiv(point.z(), 16));
        return chunk != null && allowed(point, nativePoint)
                ? MinecraftShelterPlacementProbe.ordinaryBarrel(chunk, nativePoint, world) : null;
    }

    /** Transfer the worker's actual inventory stack, with no loose-item copy. */
    int deposit(BlockPoint stock, BlockPoint standing, net.minecraft.world.Container carrier) {
        if (!StarterWoodSearch.stockAdjacent(standing, stock) || !safeBerth(standing)) return 0;
        var held = carrier.getItem(0);
        var barrel = barrel(stock);
        int count = held.getCount();
        if (!oakCargo(held) || barrel == null || !stock(stock).isSomeAnd(state ->
                state.freeLogSpace() >= count)) return 0;
        var remaining = HopperBlockEntity.addItem(carrier, barrel, held, null);
        carrier.setItem(0, remaining);
        return count - remaining.getCount();
    }

    static boolean oakCargo(ItemStack stack) {
        return stack.is(Items.OAK_LOG) && stack.getCount() > 0 && stack.getCount() <= StarterWoodSearch.MAX_TRUNK
                && stack.getComponentsPatch().isEmpty();
    }

    static boolean oneOakLog(ItemStack stack) {
        return stack.is(Items.OAK_LOG) && stack.getCount() == 1 && stack.getComponentsPatch().isEmpty();
    }

    static boolean dropsEnabled(ServerPlayer player) {
        return player.level().getGameRules().get(net.minecraft.world.level.gamerules.GameRules.BLOCK_DROPS);
    }

    /** After exact live admission, remove from the crown down; only vanilla block drops are produced. */
    FellingReceipt fell(StarterWoodSearch.Work work) {
        var root = pos(work.root());
        var dropBox = new AABB(root.getX() - 1, root.getY() - 1, root.getZ() - 1,
                root.getX() + 2, root.getY() + work.logCount() + 1, root.getZ() + 2);
        var before = looseLogs(dropBox).stream().map(ItemEntity::getUUID).toList();
        int count = 0;
        for (int height = work.logCount() - 1; height >= 0; height--) {
            var log = new BlockPoint(work.root().x(), work.root().y() + height, work.root().z());
            if (!dropsEnabled(owner) || terrain(log) != Cell.OAK_TRUNK || !owner.level().destroyBlock(pos(log), true)) break;
            count++;
        }
        var after = looseLogs(dropBox).stream().map(ItemEntity::getUUID).toList();
        // Only a complete, unambiguous set of newly spawned vanilla drops grants custody.
        return new FellingReceipt(count, StarterWoodSearch.freshDropIds(before, after, count, work.logCount()));
    }

    private List<ItemEntity> looseLogs(AABB bounds) {
        var result = new ArrayList<ItemEntity>(StarterWoodSearch.DROP_SCAN_LIMIT);
        owner.level().getEntities(EntityTypeTest.forClass(ItemEntity.class), bounds, MinecraftStarterWoodSurvey::singleLog,
                result, StarterWoodSearch.DROP_SCAN_LIMIT);
        return result;
    }

    boolean allowedItem(ItemEntity item) {
        if (item.level() != owner.level()) return false;
        var pos = item.blockPosition();
        var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        return owner.level().getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16),
                Math.floorDiv(point.z(), 16)) != null && allowed(point, pos);
    }

    static boolean singleLog(ItemEntity item) {
        var stack = item.getItem();
        return item.isAlive() && !item.isPassenger() && item.getOwner() == null && oneOakLog(stack);
    }

    BlockState rock(BlockPoint point) {
        var p = pos(point);
        var loaded = owner.level().getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16),
                Math.floorDiv(point.z(), 16));
        if (loaded == null || !allowed(point, p)) return null;
        var state = loaded.getBlockState(p);
        return MinecraftStarterStone.dropFor(state) == null ? null : state;
    }

    boolean safeBerth(BlockPoint point) {
        return allowed(point, pos(point))
                && new MinecraftCitizenSpawnProbe(owner.level()).readTravel(point) == CitizenSpawnSearch.Observation.CANDIDATE;
    }

    private boolean allowed(BlockPoint point, BlockPos nativePoint) {
        return territory.contains(point) && owner.level().getWorldBorder().isWithinBounds(nativePoint)
                && owner.level().mayInteract(owner, nativePoint);
    }

    private static BlockPos pos(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }
}
