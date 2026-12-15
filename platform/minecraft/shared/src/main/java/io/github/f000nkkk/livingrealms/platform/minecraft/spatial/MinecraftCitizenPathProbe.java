package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/**
 * Read-only conservative terrain adapter. Only level walking between supported
 * two-block air columns is admitted. Climbing, falling, dynamic collision,
 * other entities and third-party protection require separate movement admission.
 */
final class MinecraftCitizenPathProbe implements CitizenPathSearch.Reader {
    private final BooleanSupplier current;
    private final Predicate<BlockPoint> permitted;
    private final Function<BlockPoint, CitizenSpawnSearch.Observation> terrain;
    private final Set<BlockPoint> occupied;

    MinecraftCitizenPathProbe(ServerLevel level, ServerPlayer player, Set<BlockPoint> occupied) {
        this(() -> level.getServer().isSameThread() && player.level() == level
                        && !player.isSpectator() && player.mayBuild(),
                point -> {
                    var position = block(point);
                    return level.getWorldBorder().isWithinBounds(position)
                            && level.mayInteract(player, position)
                            && level.mayInteract(player, position.above())
                            && level.mayInteract(player, position.below());
                }, new MinecraftCitizenSpawnProbe(level)::readTravel, occupied);
        requireNonNull(player);
    }

    /**
     * Autonomous read-only preflight, not a bypass of player permissions.
     * The owner supplies a current settlement authorization and an independent
     * per-cell read policy, including any external protection integration.
     * Both feet, head and support must belong to the authorized territory.
     */
    static MinecraftCitizenPathProbe forTransport(ServerLevel level, Cuboid territory,
            BooleanSupplier current, Predicate<BlockPoint> cellAllowed, Set<BlockPoint> occupied) {
        requireNonNull(level);
        requireNonNull(territory);
        requireNonNull(current);
        requireNonNull(cellAllowed);
        return new MinecraftCitizenPathProbe(
                () -> level.getServer().isSameThread() && current.getAsBoolean(),
                point -> columnAllowed(territory, point, cell -> level.getWorldBorder().isWithinBounds(block(cell))
                        && cellAllowed.test(cell)),
                new MinecraftCitizenSpawnProbe(level)::readTravel, occupied);
    }

    static boolean columnAllowed(Cuboid territory, BlockPoint point, Predicate<BlockPoint> cellAllowed) {
        if (!territory.contains(point) || point.y() <= territory.min().y()
                || point.y() >= territory.max().y()) {
            return false;
        }
        return cellAllowed.test(point)
                && cellAllowed.test(new BlockPoint(point.x(), point.y() + 1, point.z()))
                && cellAllowed.test(new BlockPoint(point.x(), point.y() - 1, point.z()));
    }

    MinecraftCitizenPathProbe(BooleanSupplier current, Predicate<BlockPoint> permitted,
            Function<BlockPoint, CitizenSpawnSearch.Observation> terrain, Set<BlockPoint> occupied) {
        this.current = requireNonNull(current);
        this.permitted = requireNonNull(permitted);
        this.terrain = requireNonNull(terrain);
        this.occupied = requireNonNull(occupied);
    }

    @Override public CitizenPathSearch.Edge read(BlockPoint from, BlockPoint to) {
        if (!current.getAsBoolean()) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        if (occupied.contains(to) || from.y() != to.y() || Math.abs((long) from.x() - to.x())
                + Math.abs((long) from.z() - to.z()) != 1
                || !permitted.test(from) || !permitted.test(to)) {
            return CitizenPathSearch.Edge.BLOCKED;
        }
        var source = terrain.apply(from);
        var destination = terrain.apply(to);
        if (source == CitizenSpawnSearch.Observation.BLOCKED || destination == CitizenSpawnSearch.Observation.BLOCKED) {
            return CitizenPathSearch.Edge.BLOCKED;
        }
        if (source == CitizenSpawnSearch.Observation.UNAVAILABLE
                || destination == CitizenSpawnSearch.Observation.UNAVAILABLE) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        return CitizenPathSearch.Edge.PASSABLE;
    }

    /** Check a stationary stance without inventing a zero-length movement edge. */
    CitizenPathSearch.Edge standing(BlockPoint point) {
        if (!current.getAsBoolean()) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        if (occupied.contains(point) || !permitted.test(point)) {
            return CitizenPathSearch.Edge.BLOCKED;
        }
        return switch (terrain.apply(point)) {
            case CANDIDATE -> CitizenPathSearch.Edge.PASSABLE;
            case BLOCKED -> CitizenPathSearch.Edge.BLOCKED;
            case UNAVAILABLE -> CitizenPathSearch.Edge.UNAVAILABLE;
        };
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }
}
