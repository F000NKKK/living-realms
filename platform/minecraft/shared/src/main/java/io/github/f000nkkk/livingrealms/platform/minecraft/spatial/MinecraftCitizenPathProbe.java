package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;

import static java.util.Objects.requireNonNull;

/**
 * Read-only conservative terrain adapter. Only level walking between supported
 * two-block air columns is admitted. Climbing, falling, dynamic collision,
 * other entities and third-party protection require separate movement admission.
 */
final class MinecraftCitizenPathProbe implements CitizenPathSearch.Reader {

    private final ServerLevel level;
    private final ServerPlayer player;
    private final MinecraftCitizenSpawnProbe terrain;
    private final Set<BlockPoint> occupied;

    MinecraftCitizenPathProbe(ServerLevel level, ServerPlayer player, Set<BlockPoint> occupied) {
        this.level = requireNonNull(level);
        this.player = requireNonNull(player);
        terrain = new MinecraftCitizenSpawnProbe(level);
        this.occupied = requireNonNull(occupied);
    }

    @Override
    public CitizenPathSearch.Edge read(BlockPoint from, BlockPoint to) {
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        if (occupied.contains(to) || from.y() != to.y() || Math.abs((long) from.x() - to.x())
                + Math.abs((long) from.z() - to.z()) != 1) {
            return CitizenPathSearch.Edge.BLOCKED;
        }
        var source = terrain.readTravel(from);
        var destination = terrain.readTravel(to);
        if (source == CitizenSpawnSearch.Observation.BLOCKED || destination == CitizenSpawnSearch.Observation.BLOCKED) {
            return CitizenPathSearch.Edge.BLOCKED;
        }
        if (source == CitizenSpawnSearch.Observation.UNAVAILABLE || destination == CitizenSpawnSearch.Observation.UNAVAILABLE) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        return permitted(from) && permitted(to) ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
    }

    /** Check a stationary stance without inventing a zero-length movement edge. */
    CitizenPathSearch.Edge standing(BlockPoint point) {
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        if (occupied.contains(point) || !permitted(point)) return CitizenPathSearch.Edge.BLOCKED;
        return switch (terrain.readTravel(point)) {
            case CANDIDATE -> CitizenPathSearch.Edge.PASSABLE;
            case BLOCKED -> CitizenPathSearch.Edge.BLOCKED;
            case UNAVAILABLE -> CitizenPathSearch.Edge.UNAVAILABLE;
        };
    }

    private boolean permitted(BlockPoint point) {
        var position = new BlockPos(point.x(), point.y(), point.z());
        return level.getWorldBorder().isWithinBounds(position)
                && level.mayInteract(player, position) && level.mayInteract(player, position.above())
                && level.mayInteract(player, position.below());
    }
}
