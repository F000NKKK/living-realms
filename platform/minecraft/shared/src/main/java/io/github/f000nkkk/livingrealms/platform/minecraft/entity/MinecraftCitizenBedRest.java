package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

/** Read-only validation of an already authorized bed; never force a chunk or set occupied. */
final class MinecraftCitizenBedRest {
    private MinecraftCitizenBedRest() {}

    static boolean available(ServerLevel level, CitizenBedReservations.Bed bed) {
        if (!level.getServer().isSameThread()
                || !bed.dimension().toString().equals(level.dimension().identifier().toString())) return false;
        var head = loaded(level, bed.head());
        var foot = loaded(level, bed.foot());
        if (head == null || foot == null || !(head.getBlock() instanceof BedBlock)
                || head.getBlock() != foot.getBlock()
                || head.getValue(BedBlock.PART) != BedPart.HEAD || foot.getValue(BedBlock.PART) != BedPart.FOOT
                || head.getValue(BedBlock.OCCUPIED) || foot.getValue(BedBlock.OCCUPIED)) return false;
        var facing = head.getValue(BedBlock.FACING);
        return foot.getValue(BedBlock.FACING) == facing
                && (long) bed.head().x() - bed.foot().x() == facing.getStepX()
                && (long) bed.head().z() - bed.foot().z() == facing.getStepZ();
    }

    private static BlockState loaded(ServerLevel level, BlockPoint point) {
        var pos = new BlockPos(point.x(), point.y(), point.z());
        if (point.y() < level.getMinY() || (long) point.y() >= (long) level.getMinY() + level.getHeight()
                || !level.getWorldBorder().isWithinBounds(pos)) return null;
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16), Math.floorDiv(point.z(), 16));
        return chunk == null ? null : chunk.getBlockState(pos);
    }
}
