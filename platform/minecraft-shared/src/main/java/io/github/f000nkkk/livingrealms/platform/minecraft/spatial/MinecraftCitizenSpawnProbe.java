package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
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
        return isSupport(floor) && isClear(body) && isClear(head)
                ? CitizenSpawnSearch.Observation.CANDIDATE : CitizenSpawnSearch.Observation.BLOCKED;
    }

    /**
     * Detached surface observation for future half-height clearance. Does not
     * change the existing spawn or route reader or authorize a move.
     */
    Option<CitizenFootSupport> sampleFootSupport(BlockPoint feet) {
        var flat = read(feet);
        if (flat == CitizenSpawnSearch.Observation.CANDIDATE) {
            return some(new CitizenFootSupport(feet, CitizenFootSupport.Surface.FULL_BLOCK_BELOW));
        }
        // The extra half block requires three in-column blocks for head clearance.
        if (flat == CitizenSpawnSearch.Observation.UNAVAILABLE
                || (long) feet.y() + 2 >= (long) level.getMinY() + level.getHeight()) {
            return none();
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(feet.x(), CHUNK_BLOCKS),
                Math.floorDiv(feet.z(), CHUNK_BLOCKS));
        if (chunk == null) {
            return none();
        }
        var support = chunk.getBlockState(position.set(feet.x(), feet.y(), feet.z()));
        if (!support.is(Blocks.STONE_SLAB) || support.getValue(SlabBlock.TYPE) != SlabType.BOTTOM
                || support.getValue(SlabBlock.WATERLOGGED)) {
            return none();
        }
        var head = chunk.getBlockState(position.set(feet.x(), feet.y() + 1, feet.z())).getBlock();
        var upperHead = chunk.getBlockState(position.set(feet.x(), feet.y() + 2, feet.z())).getBlock();
        return isClear(head) && isClear(upperHead)
                ? some(new CitizenFootSupport(feet, CitizenFootSupport.Surface.LOWER_SLAB_IN_CELL)) : none();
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
