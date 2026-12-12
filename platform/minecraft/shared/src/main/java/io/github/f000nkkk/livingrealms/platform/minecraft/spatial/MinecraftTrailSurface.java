package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.TrailStrip.Work;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;

/** Loaded-only adapter; translates only uncovered grass or bare dirt into the vanilla dirt path. */
final class MinecraftTrailSurface {
    private final ServerPlayer owner;
    private final Cuboid territory;

    MinecraftTrailSurface(ServerPlayer owner, Cuboid territory) {
        this.owner = owner;
        this.territory = territory;
    }

    BlockState workable(Work work) {
        var ground = pos(work.soil());
        var level = owner.level();
        if (!level.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !allowed(work.soil()) || !allowed(new BlockPoint(ground.getX(), ground.getY() + 1, ground.getZ()))
                || !allowed(work.stance()) || !allowed(new BlockPoint(work.stance().x(), work.stance().y() + 1, work.stance().z()))
                || !allowed(new BlockPoint(work.stance().x(), work.stance().y() - 1, work.stance().z()))
                || new MinecraftCitizenSpawnProbe(level).readTravel(work.stance()) != CitizenSpawnSearch.Observation.CANDIDATE
                || !level.getBlockState(ground.above()).isAir()
                || !level.getEntities((Entity) null, new AABB(ground.above()), entity -> !entity.isRemoved()).isEmpty()) return null;
        var state = level.getBlockState(ground);
        return state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK) ? state : null;
    }

    boolean flatten(Work work, BlockState expected, CitizenEntity worker) {
        if (workable(work) != expected) return false;
        var level = owner.level();
        var ground = pos(work.soil());
        if (!level.setBlockAndUpdate(ground, Blocks.DIRT_PATH.defaultBlockState())) return false;
        level.playSound(null, ground, SoundEvents.SHOVEL_FLATTEN.value(), SoundSource.BLOCKS, 1, 1);
        level.gameEvent(worker, GameEvent.BLOCK_CHANGE, ground);
        return level.getBlockState(ground).is(Blocks.DIRT_PATH);
    }

    private boolean allowed(BlockPoint point) {
        var level = owner.level();
        var cell = pos(point);
        return territory.contains(point) && level.getWorldBorder().isWithinBounds(cell)
                && level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16), Math.floorDiv(point.z(), 16)) != null
                && level.mayInteract(owner, cell);
    }

    private static BlockPos pos(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }
}
