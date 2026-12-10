package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenProjectionBatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import static java.util.Objects.requireNonNull;

/** Owner-thread, loaded-only native adapter for an explicit stationary projection. */
final class MinecraftCitizenProjection implements CitizenProjectionBatch.Adapter {

    private static final int CHUNK_BLOCKS = 16;
    private static final int COLLISION_CHUNK_MARGIN = 1;

    private final ServerLevel level;
    private final ServerPlayer player;
    private final MinecraftCitizenSpawnProbe probe;
    private final BiPredicate<UUID, BlockPoint> authorized;
    private final Function<UUID, Option<CitizenAppearance>> appearances;
    private final CitizenArrivalFacing arrivals;

    MinecraftCitizenProjection(ServerLevel level, ServerPlayer player,
            BiPredicate<UUID, BlockPoint> authorized, Function<UUID, Option<CitizenAppearance>> appearances,
            CitizenArrivalFacing arrivals) {
        this.level = requireNonNull(level);
        this.player = requireNonNull(player);
        this.authorized = requireNonNull(authorized);
        this.appearances = requireNonNull(appearances);
        this.arrivals = requireNonNull(arrivals);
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

    /**
     * Resolve the exact bound projection at an expected interpolation sample.
     * Both endpoint sites and the whole swept corridor are checked again every
     * tick, including the path back to the authoritative starting cell.
     */
    CitizenEntity movable(UUID citizen, UUID settlement, CitizenStepMotion motion, int tick) {
        var from = motion.start();
        var to = motion.end();
        var expected = motion.sample(tick).ok().toOptional().orElseThrow();
        if (!current() || !authorized.test(citizen, from)
                || site(settlement, from) != CitizenProjectionBatch.Site.READY
                || site(settlement, to) != CitizenProjectionBatch.Site.READY) {
            return null;
        }
        var existing = level.getEntityInAnyDimension(citizen);
        if (!(existing instanceof CitizenEntity projection) || !projection.belongsToProjection(settlement)
                || projection.level() != level || !projection.isAlive()
                || !atSample(projection, expected)) {
            return null;
        }
        double x0 = from.x() + 0.5 - expected.x();
        double z0 = from.z() + 0.5 - expected.z();
        double x1 = to.x() + 0.5 - expected.x();
        double z1 = to.z() + 0.5 - expected.z();
        var box = projection.getBoundingBox();
        var swept = new AABB(box.minX + Math.min(x0, x1), box.minY, box.minZ + Math.min(z0, z1),
                box.maxX + Math.max(x0, x1), box.maxY, box.maxZ + Math.max(z0, z1));
        if (!level.noCollision(projection, swept)
                || !level.getEntities(projection, swept, candidate -> true).isEmpty()) {
            return null;
        }
        return current() && authorized.test(citizen, from)
                && level.getEntityInAnyDimension(citizen) == projection
                && projection.isAlive() && atSample(projection, expected) ? projection : null;
    }

    private static boolean atSample(CitizenEntity projection, CitizenStepMotion.Sample sample) {
        return projection.getX() == sample.x() && projection.getY() == sample.y()
                && projection.getZ() == sample.z();
    }

    /** Existing projections grow only while the whole adult collision envelope is safe.
     * The site contract already verifies the loaded neighborhood.
     */
    void refreshAppearance(CitizenEntity entity, UUID settlement, BlockPoint point) {
        UUID citizen = entity.getUUID();
        if (!current() || !authorized.test(citizen, point)
                || identity(citizen, settlement, point) != CitizenProjectionBatch.Identity.MATCHING
                || site(settlement, point) != CitizenProjectionBatch.Site.READY) return;
        appearances.apply(citizen).inspect(appearance -> {
            var old = entity.getBoundingBox();
            double currentScale = entity.getScale();
            if (appearance.scale() > currentScale) {
                double ratio = appearance.scale() / currentScale;
                double halfWidth = (old.maxX - old.minX) * ratio / 2.0;
                double halfDepth = (old.maxZ - old.minZ) * ratio / 2.0;
                var expanded = new AABB(entity.getX() - halfWidth, old.minY, entity.getZ() - halfDepth,
                        entity.getX() + halfWidth, old.minY + (old.maxY - old.minY) * ratio,
                        entity.getZ() + halfDepth);
                if (!level.noCollision(entity, expanded)
                        || !level.getEntities(entity, expanded, candidate -> true).isEmpty()) return;
            }
            entity.applyAppearance(appearance, wardrobe(point));
        });
    }

    /** Called only after loaded-site and owner-thread validation. Occupation and
     * personal means remain unknown until their authoritative simulation exists. */
    private CitizenWardrobe.Context wardrobe(BlockPoint point) {
        float temperature = level.getBiome(block(point)).value().getBaseTemperature();
        return new CitizenWardrobe.Context(CitizenWardrobe.climate(temperature),
                CitizenWardrobe.Occupation.UNASSIGNED, CitizenWardrobe.Means.UNKNOWN);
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
        appearances.apply(citizen).inspect(appearance -> entity.applyAppearance(appearance, wardrobe(point)));
        entity.setNoGravity(true);
        float yaw = arrivals.yawAt(citizen, settlement, point);
        entity.snapTo(point.x() + 0.5, point.y(), point.z() + 0.5, yaw, 0.0F);
        entity.setYBodyRot(yaw);
        entity.setYHeadRot(yaw);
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
