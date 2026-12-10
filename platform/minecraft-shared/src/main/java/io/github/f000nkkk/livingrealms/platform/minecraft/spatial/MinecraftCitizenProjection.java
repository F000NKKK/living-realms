package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import java.util.function.BiPredicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenProjectionBatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import static java.util.Objects.requireNonNull;

/** Owner-thread, loaded-only native adapter for an explicit stationary projection. */
final class MinecraftCitizenProjection implements CitizenProjectionBatch.Adapter {

    private static final int CHUNK_BLOCKS = 16;
    private static final int COLLISION_CHUNK_MARGIN = 1;

    private final ServerLevel level;
    private final ServerPlayer player;
    private final MinecraftCitizenSpawnProbe probe;
    private final BiPredicate<UUID, BlockPoint> authorized;

    MinecraftCitizenProjection(ServerLevel level, ServerPlayer player,
            BiPredicate<UUID, BlockPoint> authorized) {
        this.level = requireNonNull(level);
        this.player = requireNonNull(player);
        this.authorized = requireNonNull(authorized);
        probe = new MinecraftCitizenSpawnProbe(level);
    }

    private boolean current() {
        return level.getServer().isSameThread() && player.level() == level
                && !player.isSpectator() && player.mayBuild();
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    @Override
    public CitizenProjectionBatch.Identity identity(UUID citizen, UUID settlement, BlockPoint point) {
        if (!current()) {
            return CitizenProjectionBatch.Identity.UNKNOWN;
        }
        var existing = level.getEntityInAnyDimension(citizen);
        if (existing != null) {
            return existing instanceof CitizenEntity projection && projection.belongsToProjection(settlement)
                    && existing.level() == level
                    && existing.isAlive() && existing.blockPosition().equals(block(point))
                    ? CitizenProjectionBatch.Identity.MATCHING : CitizenProjectionBatch.Identity.CONFLICT;
        }
        // This entity type is explicitly noSave: no independent dormant saved projection.
        return CitizenProjectionBatch.Identity.ABSENT;
    }

    @Override
    public CitizenProjectionBatch.Site site(UUID settlement, BlockPoint point) {
        if (!current()) {
            return CitizenProjectionBatch.Site.UNAVAILABLE;
        }
        int chunkX = Math.floorDiv(point.x(), CHUNK_BLOCKS);
        int chunkZ = Math.floorDiv(point.z(), CHUNK_BLOCKS);
        if (!level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(chunkX, chunkZ))) {
            return CitizenProjectionBatch.Site.UNAVAILABLE;
        }
        // Conservative loaded neighborhood for vanilla collision and entity queries.
        for (int dx = -COLLISION_CHUNK_MARGIN; dx <= COLLISION_CHUNK_MARGIN; dx++) {
            for (int dz = -COLLISION_CHUNK_MARGIN; dz <= COLLISION_CHUNK_MARGIN; dz++) {
                if (level.getChunkSource().getChunkNow(chunkX + dx, chunkZ + dz) == null) {
                    return CitizenProjectionBatch.Site.UNAVAILABLE;
                }
            }
        }
        var observation = probe.read(point);
        if (observation == CitizenSpawnSearch.Observation.UNAVAILABLE) {
            return CitizenProjectionBatch.Site.UNAVAILABLE;
        }
        var position = block(point);
        return observation == CitizenSpawnSearch.Observation.CANDIDATE
                && level.getWorldBorder().isWithinBounds(position)
                && level.mayInteract(player, position) && level.mayInteract(player, position.above())
                && level.mayInteract(player, position.below())
                ? CitizenProjectionBatch.Site.READY : CitizenProjectionBatch.Site.BLOCKED;
    }

    @Override
    public boolean createIfAbsent(UUID citizen, UUID settlement, BlockPoint point) {
        if (!current() || !authorized.test(citizen, point)
                || identity(citizen, settlement, point) != CitizenProjectionBatch.Identity.ABSENT
                || site(settlement, point) != CitizenProjectionBatch.Site.READY) {
            return false;
        }
        var entity = new CitizenEntity(CitizenEntities.type(), level);
        entity.setUUID(citizen);
        entity.bindProjection(settlement);
        entity.setNoGravity(true);
        entity.snapTo(point.x() + 0.5, point.y(), point.z() + 0.5, 0.0F, 0.0F);
        if (!level.noCollision(entity)
                || !level.getEntities(entity, entity.getBoundingBox(), candidate -> true).isEmpty()) {
            return false;
        }
        return current() && authorized.test(citizen, point)
                && identity(citizen, settlement, point) == CitizenProjectionBatch.Identity.ABSENT
                && site(settlement, point) == CitizenProjectionBatch.Site.READY
                && level.addFreshEntity(entity);
    }
}
