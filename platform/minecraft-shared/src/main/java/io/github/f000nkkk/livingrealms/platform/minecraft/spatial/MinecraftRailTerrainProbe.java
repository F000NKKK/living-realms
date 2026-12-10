package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.EngineeringRouteSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/** Loaded-only conservative railway survey, on the authenticated server thread. No clearing or writes. */
final class MinecraftRailTerrainProbe implements ShelterSiteSearch.Reader {
    private static final int CHUNK_BLOCKS = 16;
    private static final int HEADROOM_BLOCKS = 2;
    private static final int RAIL_CELL_COST = 1;

    private final ServerLevel level;
    private final ServerPlayer player;
    private final Cuboid territory;

    MinecraftRailTerrainProbe(ServerLevel level, ServerPlayer player, Cuboid territory) {
        this.level = requireNonNull(level);
        this.player = requireNonNull(player);
        this.territory = requireNonNull(territory);
    }

    @Override
    public ShelterSiteSearch.Observation read(BlockPoint point) {
        requireNonNull(point);
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator()
                || !player.mayBuild()) {
            return ShelterSiteSearch.Observation.UNAVAILABLE;
        }
        if (!territory.contains(point) || point.y() < level.getMinY()
                || (long) point.y() >= (long) level.getMinY() + level.getHeight()) {
            return ShelterSiteSearch.Observation.BLOCKED;
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), CHUNK_BLOCKS),
                Math.floorDiv(point.z(), CHUNK_BLOCKS));
        if (chunk == null) {
            return ShelterSiteSearch.Observation.UNAVAILABLE;
        }
        var position = new BlockPos(point.x(), point.y(), point.z());
        if (!level.getWorldBorder().isWithinBounds(position) || !level.mayInteract(player, position)) {
            return ShelterSiteSearch.Observation.BLOCKED;
        }
        var block = chunk.getBlockState(position).getBlock();
        if (MinecraftCitizenSpawnProbe.isClear(block)) {
            return ShelterSiteSearch.Observation.CLEAR;
        }
        return MinecraftCitizenSpawnProbe.isSupport(block)
                ? ShelterSiteSearch.Observation.SUPPORT : ShelterSiteSearch.Observation.BLOCKED;
    }

    /** Unit cost for known supported air corridors. Geometry and complete footprint are validated separately. */
    int cost(BlockPoint from, BlockPoint to) {
        if (to.y() <= territory.min().y() || (long) to.y() + HEADROOM_BLOCKS > territory.max().y()) {
            return EngineeringRouteSearch.BLOCKED;
        }
        var support = read(new BlockPoint(to.x(), to.y() - 1, to.z()));
        if (support == ShelterSiteSearch.Observation.UNAVAILABLE) {
            return EngineeringRouteSearch.UNAVAILABLE;
        }
        if (support != ShelterSiteSearch.Observation.SUPPORT) {
            return EngineeringRouteSearch.BLOCKED;
        }
        for (int offset = 0; offset <= HEADROOM_BLOCKS; offset++) {
            var clearance = read(new BlockPoint(to.x(), to.y() + offset, to.z()));
            if (clearance == ShelterSiteSearch.Observation.UNAVAILABLE) {
                return EngineeringRouteSearch.UNAVAILABLE;
            }
            if (clearance != ShelterSiteSearch.Observation.CLEAR) {
                return EngineeringRouteSearch.BLOCKED;
            }
        }
        return RAIL_CELL_COST;
    }
}
