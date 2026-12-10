package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.DemographicSupplySurvey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.LevelChunk;

import static java.util.Objects.requireNonNull;

/** No forced loads, loot generation, inventory writes or access outside the opted-in region. */
final class MinecraftDemographicSupplyReader implements DemographicSupplySurvey.Reader {
    private static final int CHUNK_BLOCKS = 16;
    private static final int MAX_CONTAINER_SLOTS = 27;

    private final ServerPlayer owner;
    private final Cuboid region;

    MinecraftDemographicSupplyReader(ServerPlayer owner, Cuboid region) {
        this.owner = requireNonNull(owner);
        this.region = requireNonNull(region);
    }

    private LevelChunk loadedAuthorized(BlockPos pos) {
        var level = owner.level();
        if (!level.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !region.contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || pos.getY() < level.getMinY() || (long) pos.getY() >= (long) level.getMinY() + level.getHeight()
                || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(owner, pos)) return null;
        return level.getChunkSource().getChunkNow(Math.floorDiv(pos.getX(), CHUNK_BLOCKS),
                Math.floorDiv(pos.getZ(), CHUNK_BLOCKS));
    }

    @Override
    public DemographicSupplySurvey.Cell read(BlockPoint point) {
        var pos = new BlockPos(point.x(), point.y(), point.z());
        var chunk = loadedAuthorized(pos);
        if (chunk == null) return DemographicSupplySurvey.Cell.UNAVAILABLE;
        var state = chunk.getBlockState(pos);
        if (state.getBlock() instanceof BedBlock) {
            if (state.getValue(BedBlock.PART) != BedPart.HEAD) return DemographicSupplySurvey.Cell.EMPTY;
            var facing = state.getValue(BedBlock.FACING);
            var foot = pos.relative(facing.getOpposite());
            var footChunk = loadedAuthorized(foot);
            if (footChunk == null) return DemographicSupplySurvey.Cell.UNAVAILABLE;
            var other = footChunk.getBlockState(foot);
            if (other.getBlock() != state.getBlock() || other.getValue(BedBlock.PART) != BedPart.FOOT
                    || other.getValue(BedBlock.FACING) != facing) return DemographicSupplySurvey.Cell.UNAVAILABLE;
            return new DemographicSupplySurvey.Cell(true, 0, 1);
        }
        if (state.getBlock() != Blocks.CHEST && state.getBlock() != Blocks.BARREL) {
            return DemographicSupplySurvey.Cell.EMPTY;
        }
        var entity = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        if (!(entity instanceof RandomizableContainerBlockEntity inventory) || inventory.getLootTable() != null
                || inventory.getContainerSize() > MAX_CONTAINER_SLOTS) return DemographicSupplySurvey.Cell.UNAVAILABLE;
        long food = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.has(DataComponents.FOOD)) food += stack.getCount();
        }
        return new DemographicSupplySurvey.Cell(true, food, 0);
    }
}
