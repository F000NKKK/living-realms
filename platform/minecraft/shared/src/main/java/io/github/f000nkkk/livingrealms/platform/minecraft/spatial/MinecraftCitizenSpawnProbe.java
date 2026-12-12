package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.ConstructionScaffold;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;

import static java.util.Objects.requireNonNull;

/**
 * Conservative loaded-only terrain probe for a two-block-tall citizen.
 * A positive result is not spawn authorization: entity occupancy, world
 * border, protection and the actual entity shape must be checked at spawn.
 */
final class MinecraftCitizenSpawnProbe implements CitizenSpawnSearch.Reader {

    enum Usage { SPAWN, TRAVEL, WORK_DECK }

    private static final int CHUNK_BLOCKS = 16;
    private final ServerLevel level;
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

    private final MinecraftScaffoldSupport scaffoldSupport;

    MinecraftCitizenSpawnProbe(ServerLevel level) {
        this.level = requireNonNull(level);
        this.scaffoldSupport = new MinecraftScaffoldSupport(this::loadedState);
    }

    @Override
    public CitizenSpawnSearch.Observation read(BlockPoint feet) {
        return observe(feet, Usage.SPAWN);
    }

    /** Residents can cross decks and stable vanilla scaffolding; founders still need permanent ground. */
    CitizenSpawnSearch.Observation readTravel(BlockPoint feet) {
        return observe(feet, Usage.TRAVEL);
    }

    /** Work requires a dry deck below and two clear cells, never the ladder shaft itself. */
    CitizenSpawnSearch.Observation readWorkStand(BlockPoint feet) {
        return observe(feet, Usage.WORK_DECK);
    }

    private CitizenSpawnSearch.Observation observe(BlockPoint feet, Usage usage) {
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
        var floor = chunk.getBlockState(position.set(feet.x(), feet.y() - 1, feet.z()));
        var body = chunk.getBlockState(position.set(feet.x(), feet.y(), feet.z()));
        var head = chunk.getBlockState(position.set(feet.x(), feet.y() + 1, feet.z()));
        var candidate = terrain(floor, body, head, usage);
        if (usage == Usage.WORK_DECK && candidate == CitizenSpawnSearch.Observation.CANDIDATE
                && isUsableScaffolding(floor) && !scaffoldSupport.confirmed(feet.x(), feet.y() - 1, feet.z(), floor)) {
            return CitizenSpawnSearch.Observation.BLOCKED;
        }
        return candidate;
    }

    boolean anchoredScaffold(BlockPoint point) {
        var state = loadedState(position.set(point.x(), point.y(), point.z()));
        return state != null && scaffoldSupport.confirmed(point.x(), point.y(), point.z(), state);
    }

    private BlockState loadedState(BlockPos at) {
        if (at.getY() < level.getMinY() || (long) at.getY() >= (long) level.getMinY() + level.getHeight()) return null;
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(at.getX(), CHUNK_BLOCKS),
                Math.floorDiv(at.getZ(), CHUNK_BLOCKS));
        return chunk == null ? null : chunk.getBlockState(at);
    }

    static CitizenSpawnSearch.Observation terrain(BlockState floor, BlockState body, BlockState head, Usage usage) {
        boolean supported = isSupport(floor.getBlock())
                || (usage != Usage.SPAWN && isUsableScaffolding(floor))
                || (usage == Usage.TRAVEL && floor.getBlock().builtInRegistryHolder().is(ConstructionScaffold.KEY));
        boolean allowShaft = usage == Usage.TRAVEL;
        return supported && clearBody(body, allowShaft) && clearBody(head, allowShaft)
                ? CitizenSpawnSearch.Observation.CANDIDATE : CitizenSpawnSearch.Observation.BLOCKED;
    }

    static boolean isUsableScaffolding(BlockState state) {
        return (state.is(Blocks.SCAFFOLDING) || state.getBlock() instanceof RealmScaffolding)
                // Read the explicit property as well: loader-specific fluid hooks may
                // not yet be initialized in bootstrap or may disagree with the state.
                && !state.getValue(ScaffoldingBlock.WATERLOGGED)
                && state.getFluidState().isEmpty()
                && state.getValue(ScaffoldingBlock.DISTANCE) < ScaffoldingBlock.STABILITY_MAX_DISTANCE;
    }

    // Exact vanilla blocks only: no shape callback, neighboring chunk read,
    // waterlogged support, partial block, or arbitrary modded behavior.
    static boolean isSupport(Block block) {
        return block == Blocks.STONE || block == Blocks.COBBLESTONE || block == Blocks.DIRT
                || block == Blocks.GRASS_BLOCK || block == Blocks.OAK_PLANKS;
    }

    private static boolean clearBody(BlockState state, boolean travel) {
        return isClear(state.getBlock()) || (travel && isUsableScaffolding(state));
    }

    static boolean isClear(Block block) {
        return block == Blocks.AIR || block == Blocks.CAVE_AIR;
    }
}
