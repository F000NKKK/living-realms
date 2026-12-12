package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.StorageDiscovery;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import static java.util.Objects.requireNonNull;

/** Loaded-only candidate probe. No block entity, inventory or loot access. */
final class MinecraftStorageDiscovery implements StorageDiscovery.Reader {

    private static final int CHUNK_BLOCKS = 16;

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

    MinecraftStorageDiscovery(ServerLevel level) {
        this.level = requireNonNull(level);
    }

    /** Caller must authorize the entire scan scope before probing. */
    @Override
    public StorageDiscovery.Observation read(BlockPoint point) {
        requireNonNull(point);
        if (!level.getServer().isSameThread() || point.y() < level.getMinY()
                || (long) point.y() >= (long) level.getMinY() + level.getHeight()) {
            return StorageDiscovery.Observation.UNAVAILABLE;
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), CHUNK_BLOCKS),
                Math.floorDiv(point.z(), CHUNK_BLOCKS));
        if (chunk == null) {
            return StorageDiscovery.Observation.UNAVAILABLE;
        }
        var block = chunk.getBlockState(position.set(point.x(), point.y(), point.z())).getBlock();
        return isStorage(block) ? StorageDiscovery.Observation.CANDIDATE : StorageDiscovery.Observation.OTHER;
    }

    static boolean isStorage(Block block) {
        return block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block == Blocks.BARREL
                || block == Blocks.FURNACE || block == Blocks.BLAST_FURNACE || block == Blocks.SMOKER;
    }
}
