package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.ConstructionScaffold;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import static java.util.Objects.requireNonNull;

/**
 * Conservative loaded-only terrain probe for a two-block-tall citizen.
 * A positive result is not spawn authorization: entity occupancy, world
 * border, protection and the actual entity shape must be checked at spawn.
 */
final class MinecraftCitizenSpawnProbe implements CitizenSpawnSearch.Reader {

    private static final int CHUNK_BLOCKS = 16;
    private final ServerLevel level;
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

    MinecraftCitizenSpawnProbe(ServerLevel level) {
        this.level = requireNonNull(level);
    }

    @Override
    public CitizenSpawnSearch.Observation read(BlockPoint feet) {
        return observe(feet, false);
    }

    /** Existing residents can cross full-cube scaffolds, but founders need permanent ground. */
    CitizenSpawnSearch.Observation readTravel(BlockPoint feet) {
        return observe(feet, true);
    }

    private CitizenSpawnSearch.Observation observe(BlockPoint feet, boolean travel) {
        requireNonNull(feet);
        if (!level.getServer().isSameThread()
                || (long) feet.y() - 1 < level.getMinY()
                || (long) feet.y() + 1 >= (long) level.getMinY() + level.getHeight()) {
            return CitizenSpawnSearch.Observation.UNAVAILABLE;
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(feet.x(), CHUNK_BLOCKS),
                Math.floorDiv(feet.z(), CHUNK_BLOCKS));
        if (chunk == null) {
            return CitizenSpawnSearch.Observation.UNAVAILABLE;
        }
        var floor = chunk.getBlockState(position.set(feet.x(), feet.y() - 1, feet.z())).getBlock();
        var body = chunk.getBlockState(position.set(feet.x(), feet.y(), feet.z())).getBlock();
        var head = chunk.getBlockState(position.set(feet.x(), feet.y() + 1, feet.z())).getBlock();
        boolean supported = isSupport(floor) || (travel && floor.builtInRegistryHolder().is(ConstructionScaffold.KEY));
        return supported && isClear(body) && isClear(head)
                ? CitizenSpawnSearch.Observation.CANDIDATE : CitizenSpawnSearch.Observation.BLOCKED;
    }

    // Exact vanilla blocks only: no shape callback, neighboring chunk read,
    // waterlogged support, partial block, or arbitrary modded behavior.
    static boolean isSupport(Block block) {
        return block == Blocks.STONE || block == Blocks.COBBLESTONE || block == Blocks.DIRT
                || block == Blocks.GRASS_BLOCK || block == Blocks.OAK_PLANKS;
    }

    static boolean isClear(Block block) {
        return block == Blocks.AIR || block == Blocks.CAVE_AIR;
    }
}
