package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.Rest;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenProjectionBatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-thread, loaded-only native adapter for an explicit stationary projection. */
final class MinecraftCitizenProjection implements CitizenProjectionBatch.Adapter {

    private static final int CHUNK_BLOCKS = 16;
    private static final int COLLISION_CHUNK_MARGIN = 1;
    private static final int MAX_ROUTE_EDGE_OBSERVATIONS = 64;

    private final ServerLevel level;
    private final BooleanSupplier sessionCurrent;
    private final Predicate<BlockPoint> cellAllowed;
    private final boolean transportOnly;
    private final MinecraftCitizenSpawnProbe probe;
    private final BiPredicate<UUID, Rest> authorized;
    private final Cuboid territory;
    private final Function<UUID, Option<CitizenAppearance>> appearances;
    private final Function<UUID, CitizenWardrobe.Occupation> occupations;
    private final CitizenArrivalFacing arrivals;
    private final CitizenEntity.FamilyLookup familyLookup;

    MinecraftCitizenProjection(ServerLevel level, ServerPlayer player, Cuboid territory,
            BiPredicate<UUID, Rest> authorized, Function<UUID, Option<CitizenAppearance>> appearances,
            Function<UUID, CitizenWardrobe.Occupation> occupations,
            CitizenArrivalFacing arrivals, CitizenEntity.FamilyLookup familyLookup) {
        this(level, territory, authorized, appearances, occupations, arrivals, familyLookup,
                () -> player.level() == level && !player.isSpectator() && player.mayBuild(),
                point -> level.mayInteract(player, block(point)), false);
        requireNonNull(player);
    }

    /**
     * Motion-only projection adapter for an existing resident, not spawn authority.
     * Host supplies authenticated live settlement and external protection policy.
     */
    static MinecraftCitizenProjection forTransportMovement(ServerLevel level, Cuboid territory,
            BiPredicate<UUID, Rest> authorized, BooleanSupplier current,
            Predicate<BlockPoint> cellAllowed, CitizenArrivalFacing arrivals) {
        return new MinecraftCitizenProjection(level, territory, authorized, ignored -> none(),
                ignored -> CitizenWardrobe.Occupation.UNASSIGNED, arrivals,
                (visitor, settlement, citizen) -> none(), current, cellAllowed, true);
    }

    private MinecraftCitizenProjection(ServerLevel level, Cuboid territory,
            BiPredicate<UUID, Rest> authorized, Function<UUID, Option<CitizenAppearance>> appearances,
            Function<UUID, CitizenWardrobe.Occupation> occupations, CitizenArrivalFacing arrivals,
            CitizenEntity.FamilyLookup familyLookup, BooleanSupplier sessionCurrent,
            Predicate<BlockPoint> cellAllowed, boolean transportOnly) {
        this.level = requireNonNull(level);
        this.sessionCurrent = requireNonNull(sessionCurrent);
        this.cellAllowed = requireNonNull(cellAllowed);
        this.transportOnly = transportOnly;
        this.authorized = requireNonNull(authorized);
        this.territory = requireNonNull(territory);
        this.appearances = requireNonNull(appearances);
        this.occupations = requireNonNull(occupations);
        this.arrivals = requireNonNull(arrivals);
        this.familyLookup = requireNonNull(familyLookup);
        probe = new MinecraftCitizenSpawnProbe(level);
    }

    private boolean current() {
        return level.getServer().isSameThread() && sessionCurrent.getAsBoolean();
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    @Override
    public CitizenProjectionBatch.Identity identity(UUID citizen, UUID settlement, Rest rest) {
        if (!current()) {
            return CitizenProjectionBatch.Identity.UNKNOWN;
        }
        var existing = level.getEntityInAnyDimension(citizen);
        if (existing != null) {
            return existing instanceof CitizenEntity projection && projection.belongsToProjection(settlement)
                    && existing.level() == level
                    && existing.isAlive() && atFeet(projection, rest.feet())
                    ? CitizenProjectionBatch.Identity.MATCHING : CitizenProjectionBatch.Identity.CONFLICT;
        }
        // This entity type is explicitly noSave: no independent dormant saved projection.
        return CitizenProjectionBatch.Identity.ABSENT;
    }

    @Override
    public CitizenProjectionBatch.Site site(UUID settlement, Rest rest) {
        var point = rest.point();
        if (!current()) {
            return CitizenProjectionBatch.Site.UNAVAILABLE;
        }
        if (transportOnly && (rest.offset() != 0
                || !MinecraftCitizenPathProbe.columnAllowed(territory, point, this::cellPermitted))) {
            return CitizenProjectionBatch.Site.BLOCKED;
        }
        if (!loadedNeighborhood(point)) {
            return CitizenProjectionBatch.Site.UNAVAILABLE;
        }
        if (rest.offset() != 0) {
            if (!ExperimentalFeatures.enabled()) return CitizenProjectionBatch.Site.UNAVAILABLE;
            var measured = MinecraftCitizenFootProbe.observe(level, point);
            if (!measured.available()) return CitizenProjectionBatch.Site.UNAVAILABLE;
            return measured.support().isSomeAnd(support ->
                    support.feet().equals(rest.feet()) && permittedSupport(territory, support))
                    ? CitizenProjectionBatch.Site.READY : CitizenProjectionBatch.Site.BLOCKED;
        }
        var observation = probe.readTravel(point);
        if (observation == CitizenSpawnSearch.Observation.UNAVAILABLE) {
            return CitizenProjectionBatch.Site.UNAVAILABLE;
        }
        var position = block(point);
        return observation == CitizenSpawnSearch.Observation.CANDIDATE
                && level.getWorldBorder().isWithinBounds(position)
                && cellAllowed.test(point)
                && cellAllowed.test(new BlockPoint(point.x(), point.y() + 1, point.z()))
                && cellAllowed.test(new BlockPoint(point.x(), point.y() - 1, point.z()))
                ? CitizenProjectionBatch.Site.READY : CitizenProjectionBatch.Site.BLOCKED;
    }

    private boolean loadedNeighborhood(BlockPoint point) {
        int chunkX = Math.floorDiv(point.x(), CHUNK_BLOCKS);
        int chunkZ = Math.floorDiv(point.z(), CHUNK_BLOCKS);
        if (!level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(chunkX, chunkZ))) {
            return false;
        }
        // Conservative loaded neighborhood for vanilla collision and entity queries.
        for (int dx = -COLLISION_CHUNK_MARGIN; dx <= COLLISION_CHUNK_MARGIN; dx++) {
            for (int dz = -COLLISION_CHUNK_MARGIN; dz <= COLLISION_CHUNK_MARGIN; dz++) {
                if (level.getChunkSource().getChunkNow(chunkX + dx, chunkZ + dz) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    record FootStepRehearsal(double targetY, double bodyHeight, Option<CitizenAscentRehearsal.Mode> mode,
            boolean clear, boolean previewShown, Option<CitizenFootSupport.Feet> approachLanding) {}

    /** Verify clearance and optionally display a transient pose on the stationary projection. */
    Option<FootStepRehearsal> rehearsesFootStep(UUID citizen, UUID settlement, Rest rest, BlockPoint to) {
        var from = rest.point();
        if (!current() || !territory.contains(from) || !territory.contains(to)
                || Math.abs((long) to.x() - from.x()) + Math.abs((long) to.z() - from.z()) != 1
                || !authorized.test(citizen, rest) || !loadedNeighborhood(from) || !loadedNeighborhood(to)) {
            return none();
        }
        var source = MinecraftCitizenFootProbe.sample(level, from).toOptional().orElse(null);
        var target = MinecraftCitizenFootProbe.sample(level, to).toOptional().orElse(null);
        if (source == null || target == null || !source.feet().equals(rest.feet()) || !permittedSupport(territory, source)
                || !permittedSupport(territory, target)) {
            return none();
        }
        var start = source.feet();
        if (!(level.getEntityInAnyDimension(citizen) instanceof CitizenEntity projection)
                || projection.level() != level || !projection.isAlive() || !projection.belongsToProjection(settlement)
                || !atFeet(projection, start)) {
            return none();
        }
        var box = projection.getBoundingBox();
        var plan = CitizenAscentRehearsal.plan(source, target, box.getYsize(), box.getXsize(), box.getZsize());
        boolean clear = plan.isSomeAnd(value -> clearsTransfer(territory, projection, box, source, target, value));
        boolean show = clear && source.offset() == 0
                && plan.isSomeAnd(value -> value.mode() == CitizenAscentRehearsal.Mode.STEP)
                && projection.showStepRehearsal(block(from), to.x() - from.x(), to.z() - from.z(),
                        target.feet().y() - start.y());
        var shape = bodyShape(projection);
        Option<CitizenFootSupport.Feet> approach = clear || to.y() != from.y() || source.offset() != 0
                ? none()
                : MinecraftCitizenFootProbe.approachLanding(level, to, to.x() - from.x(), to.z() - from.z(),
                        shape.standingBoots(projection.getScale()), feet -> {
                            double rise = feet.y() - start.y();
                            if (!(rise > 0 && rise <= Math.min(.5, box.getYsize() / 3))) return false;
                            var raised = new CitizenFootSupport.Feet(start.x(), feet.y(), start.z());
                            var lifted = relative(box, start, raised);
                            var landing = relative(box, start, feet);
                            return clearExtent(territory, projection, box.minmax(lifted))
                                    && clearExtent(territory, projection, lifted.minmax(landing));
                        });
        return some(new FootStepRehearsal(target.feet().y(), box.getYsize(),
                plan.map(CitizenAscentRehearsal.Plan::mode), clear, show, approach));
    }

    record FootRoute(CitizenFootSupport next, int distance) {}

    /** Read-only owner-local terrain route search. Only the first measured foothold is returned. */
    Result<FootRoute, CitizenPathSearch.Failure> rehearsesFootRoute(UUID citizen, UUID settlement,
            Rest rest, BlockPoint goal, MemoryBudget memory) {
        var from = rest.point();
        if (!current() || !authorized.test(citizen, rest)
                || !(level.getEntityInAnyDimension(citizen) instanceof CitizenEntity projection)
                || projection.level() != level || !projection.isAlive() || !projection.belongsToProjection(settlement)) {
            return err(CitizenPathSearch.Failure.INCOMPLETE);
        }
        var source = routeSupport(territory, from).toOptional().orElse(null);
        if (source == null || !source.feet().equals(rest.feet()) || !atFeet(projection, rest.feet())) return err(CitizenPathSearch.Failure.INCOMPLETE);
        var origin = source.feet();
        var body = projection.getBoundingBox();
        return CitizenPathSearch.find(territory, from, goal, memory, new CitizenPathSearch.Reader() {
            private int observations;

            @Override
            public CitizenPathSearch.Edge read(BlockPoint before, BlockPoint after) {
                if (observations >= MAX_ROUTE_EDGE_OBSERVATIONS) return CitizenPathSearch.Edge.UNAVAILABLE;
                observations++;
                var rear = routeSupport(territory, before).toOptional().orElse(null);
                var front = routeSupport(territory, after).toOptional().orElse(null);
                if (rear == null || front == null) return CitizenPathSearch.Edge.UNAVAILABLE;
                var box = relative(body, origin, rear.feet());
                return CitizenAscentRehearsal.plan(rear, front, box.getYsize(), box.getXsize(), box.getZsize())
                        .isSomeAnd(plan -> plan.mode() == CitizenAscentRehearsal.Mode.STEP
                                && clearsTransfer(territory, projection, box, rear, front, plan))
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
            }
        }).andThen(route -> routeSupport(territory, route.next()).match(
                support -> ok(new FootRoute(support, route.distance())),
                () -> err(CitizenPathSearch.Failure.INCOMPLETE)));
    }

    private Option<CitizenFootSupport> routeSupport(Cuboid territory, BlockPoint cell) {
        if (!permittedCell(territory, cell) || !loadedNeighborhood(cell)) return none();
        return MinecraftCitizenFootProbe.sample(level, cell).filter(support -> permittedSupport(territory, support));
    }

    private boolean clearsTransfer(Cuboid territory, CitizenEntity projection, AABB box, CitizenFootSupport source,
            CitizenFootSupport target, CitizenAscentRehearsal.Plan plan) {
        var start = source.feet();
        return plan.clears(sweep -> {
            var a = relative(box, start, sweep.from());
            var b = relative(box, start, sweep.to());
            return clearExtent(territory, projection, a.minmax(b));
        }, grasp -> MinecraftCitizenFootProbe.supportsGrasp(level, target, grasp)
                && clearContact(territory, projection, grasp.left(), grasp.halfWidth())
                && clearContact(territory, projection, grasp.right(), grasp.halfWidth()))
                && (plan.mode() == CitizenAscentRehearsal.Mode.CLIMB
                        || clearsWalkingStance(territory, projection, source, target, plan, box));
    }

    private static CitizenBodyShape bodyShape(CitizenEntity citizen) {
        return citizen.hasAppearance()
                ? CitizenBodyShape.forLife(citizen.visualSex(), citizen.visualStage()) : CitizenBodyShape.NEUTRAL;
    }

    private boolean clearsWalkingStance(Cuboid territory, CitizenEntity projection, CitizenFootSupport source,
            CitizenFootSupport target, CitizenAscentRehearsal.Plan plan, AABB box) {
        var shape = bodyShape(projection);
        double legLength = CitizenBodyShape.VANILLA_SEGMENT_PIXELS / 16 * projection.getScale() * shape.legLength();
        var initial = plan.walkingPose(0, legLength).toOptional();
        var terminal = plan.walkingPose(1, legLength).toOptional();
        if (initial.isEmpty() || terminal.isEmpty()) return false;
        var rear = initial.orElseThrow().feet().trail();
        var front = terminal.orElseThrow().feet().lead();
        double lateralX = (target.feet().z() - source.feet().z()) * box.getXsize() * 0.2;
        double lateralZ = (source.feet().x() - target.feet().x()) * box.getZsize() * 0.2;
        Predicate<CitizenFootSupport.Sweep> boot = sweep -> {
            double radius = MinecraftCitizenFootProbe.SOLE_RADIUS;
            var envelope = contactBox(sweep.from(), radius).minmax(contactBox(sweep.to(), radius));
            return clearExtent(territory, projection, envelope.move(lateralX, 0, lateralZ))
                    && clearExtent(territory, projection, envelope.move(-lateralX, 0, -lateralZ));
        };
        return clearsSoles(territory, projection, source, source.feet(), lateralX, lateralZ)
                && clearsSoles(territory, projection, source, rear, lateralX, lateralZ)
                && clearsSoles(territory, projection, target, front, lateralX, lateralZ)
                && clearsSoles(territory, projection, target, target.feet(), lateralX, lateralZ)
                && plan.clearsWalkingApproach(legLength, boot)
                && plan.clearsWalkingSwing(legLength, boot)
                && plan.clearsWalkingDeparture(legLength, boot);
    }

    private boolean clearsSoles(Cuboid territory, CitizenEntity projection, CitizenFootSupport support,
            CitizenFootSupport.Feet center, double lateralX, double lateralZ) {
        var left = new CitizenFootSupport.Feet(center.x() + lateralX, center.y(), center.z() + lateralZ);
        var right = new CitizenFootSupport.Feet(center.x() - lateralX, center.y(), center.z() - lateralZ);
        return MinecraftCitizenFootProbe.supportsSoles(level, support, left, right)
                && clearContact(territory, projection, left, MinecraftCitizenFootProbe.SOLE_RADIUS)
                && clearContact(territory, projection, right, MinecraftCitizenFootProbe.SOLE_RADIUS);
    }

    private boolean clearContact(Cuboid territory, CitizenEntity projection, CitizenFootSupport.Feet contact,
            double halfWidth) {
        return clearExtent(territory, projection, contactBox(contact, halfWidth));
    }

    private static AABB contactBox(CitizenFootSupport.Feet contact, double halfWidth) {
        return new AABB(contact.x() - halfWidth, contact.y(), contact.z() - halfWidth,
                contact.x() + halfWidth, contact.y() + 2 * halfWidth, contact.z() + halfWidth);
    }

    // Loose vanilla items, including timber in transit, do not obstruct a walking body.
    private boolean clearExtent(Cuboid territory, CitizenEntity projection, AABB extent) {
        return permittedExtent(territory, extent) && level.noCollision(projection, extent)
                && level.getEntities(projection, extent, candidate -> !(candidate instanceof ItemEntity)).isEmpty();
    }

    static boolean atFeet(CitizenEntity projection, CitizenFootSupport.Feet feet) {
        return feet.matches(projection.getX(), projection.getY(), projection.getZ());
    }

    private static AABB relative(AABB box, CitizenFootSupport.Feet start, CitizenFootSupport.Feet at) {
        return box.move(at.x() - start.x(), at.y() - start.y(), at.z() - start.z());
    }

    private boolean permittedSupport(Cuboid territory, CitizenFootSupport support) {
        return permittedCell(territory, support.cell()) && permittedCell(territory, support.support());
    }

    private boolean permittedCell(Cuboid territory, BlockPoint cell) {
        return territory.contains(cell) && cellPermitted(cell);
    }

    private boolean cellPermitted(BlockPoint cell) {
        return level.getWorldBorder().isWithinBounds(block(cell)) && cellAllowed.test(cell);
    }

    private boolean permittedExtent(Cuboid territory, AABB extent) {
        int minX = (int) Math.floor(extent.minX), maxX = (int) Math.floor(Math.nextDown(extent.maxX));
        int minY = (int) Math.floor(extent.minY), maxY = (int) Math.floor(Math.nextDown(extent.maxY));
        int minZ = (int) Math.floor(extent.minZ), maxZ = (int) Math.floor(Math.nextDown(extent.maxZ));
        for (long x = minX; x <= maxX; x++) {
            for (long y = minY; y <= maxY; y++) {
                for (long z = minZ; z <= maxZ; z++) {
                    var cell = new BlockPoint((int) x, (int) y, (int) z);
                    if (!permittedCell(territory, cell) || !level.getFluidState(block(cell)).isEmpty()) return false;
                }
            }
        }
        return true;
    }

    Option<CitizenStepMotion> scaffoldMotion(Rest from, BlockPoint destination) {
        return CitizenStepMotion.onScaffold(from, new Rest(destination, 0)).ok()
                .filter(motion -> current() && loadedNeighborhood(from.point()) && loadedNeighborhood(destination)
                        && connectsScaffold(from.point(), destination));
    }

    /** The last rung can open onto its own load-bearing platform, in either direction. */
    private boolean connectsScaffold(BlockPoint from, BlockPoint to) {
        var lower = from.y() < to.y() ? from : to;
        var upper = from.y() < to.y() ? to : from;
        // Scaffold motion already requires a same-column, one-block edge.
        // Never allow climbing from ground below a hanging scaffold. For a
        // top exit require two clear cells and recheck the actual load path,
        // not just the scaffold block's cached distance.
        return dryScaffold(lower) && (dryScaffold(upper)
                || (permittedCell(territory, upper)
                    && probe.readWorkStand(upper) == CitizenSpawnSearch.Observation.CANDIDATE));
    }

    CitizenPathSearch.Edge scaffoldEdge(UUID citizen, UUID settlement, Rest origin,
            BlockPoint from, BlockPoint to) {
        return scaffoldEdge(citizen, settlement, origin, from, to, none());
    }

    /** Test one live shaft edge against a proposed solid block without a world write. */
    CitizenPathSearch.Edge scaffoldEdge(UUID citizen, UUID settlement, Rest origin,
            BlockPoint from, BlockPoint to, Option<BlockPoint> proposedSolid) {
        if (!current() || !loadedNeighborhood(from) || !loadedNeighborhood(to)) {
            return CitizenPathSearch.Edge.UNAVAILABLE;
        }
        var rear = from.equals(origin.point()) ? origin : new Rest(from, 0);
        var motion = scaffoldMotion(rear, to).toOptional().orElse(null);
        if (motion == null) return CitizenPathSearch.Edge.BLOCKED;
        if (!authorized.test(citizen, origin)
                || !(level.getEntityInAnyDimension(citizen) instanceof CitizenEntity projection)
                || !projection.isAlive() || projection.level() != level || !projection.belongsToProjection(settlement)
                || !atFeet(projection, origin.feet())) return CitizenPathSearch.Edge.UNAVAILABLE;
        if (proposedSolid.isSomeAnd(solid -> scaffoldSweep(projection, motion, origin.feet()).intersects(new AABB(block(solid))))) {
            return CitizenPathSearch.Edge.BLOCKED;
        }
        return clearsScaffoldMotion(settlement, projection, motion, origin.feet())
                ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
    }

    private boolean dryScaffold(BlockPoint point) {
        return permittedCell(territory, point)
                && probe.anchoredScaffold(point);
    }

    /** The verified column is passable when climbing; all other solid, wet or occupied cells refuse. */
    private boolean clearsScaffoldMotion(UUID settlement, CitizenEntity projection, CitizenStepMotion motion,
            CitizenFootSupport.Feet current) {
        if (scaffoldMotion(motion.startRest(), motion.end()).isNone()
                || site(settlement, motion.startRest()) != CitizenProjectionBatch.Site.READY
                || site(settlement, motion.endRest()) != CitizenProjectionBatch.Site.READY) return false;
        var swept = scaffoldSweep(projection, motion, current);
        if (!permittedExtent(territory, swept) || !level.getEntities(projection, swept, candidate -> true).isEmpty()) return false;
        // A body wider than this fixed shaft cannot use a vertical transfer.
        int x = motion.start().x(), z = motion.start().z();
        if (swept.minX < x || swept.maxX > x + 1.0 || swept.minZ < z || swept.maxZ > z + 1.0) return false;
        int bottom = (int) Math.floor(swept.minY);
        int top = (int) Math.floor(Math.nextDown(swept.maxY));
        for (int y = bottom; y <= top; y++) {
            var state = level.getBlockState(new BlockPos(x, y, z));
            if (!MinecraftCitizenSpawnProbe.isClear(state.getBlock())
                    && !MinecraftCitizenSpawnProbe.isUsableScaffolding(state)) return false;
        }
        return true;
    }

    private static AABB scaffoldSweep(CitizenEntity projection, CitizenStepMotion motion,
            CitizenFootSupport.Feet current) {
        var box = projection.getBoundingBox();
        return relative(box, current, motion.startRest().feet())
                .minmax(relative(box, current, motion.endRest().feet()));
    }

    Option<CitizenStepMotion> terrainMotion(Rest from, BlockPoint destination) {
        if (!ExperimentalFeatures.enabled() || !current()
                || Math.abs((long) destination.x() - from.point().x())
                        + Math.abs((long) destination.z() - from.point().z()) != 1
                || Math.abs((long) destination.y() - from.point().y()) > 1) return none();
        return routeSupport(territory, destination).andThen(support -> {
            double units = support.offset() * CitizenPosition.REST_UNITS_PER_BLOCK;
            if (units != Math.rint(units)) return none();
            return CitizenStepMotion.onTerrain(from, new Rest(destination, (int) units)).ok();
        });
    }

    private boolean clearsTerrainMotion(CitizenEntity projection, CitizenStepMotion motion,
            CitizenStepMotion.Sample sample) {
        if (!ExperimentalFeatures.enabled()) return false;
        var from = motion.startRest();
        var to = motion.endRest();
        var source = routeSupport(territory, from.point()).toOptional().orElse(null);
        var target = routeSupport(territory, to.point()).toOptional().orElse(null);
        if (source == null || target == null || !source.feet().equals(from.feet())
                || !target.feet().equals(to.feet())) return false;
        var sampled = new CitizenFootSupport.Feet(sample.x(), sample.y(), sample.z());
        var box = relative(projection.getBoundingBox(), sampled, source.feet());
        return CitizenAscentRehearsal.plan(source, target, box.getYsize(), box.getXsize(), box.getZsize())
                .isSomeAnd(plan -> plan.mode() == CitizenAscentRehearsal.Mode.STEP
                        && clearsTransfer(territory, projection, box, source, target, plan));
    }

    /**
     * Resolve the exact bound projection at an expected interpolation sample.
     * Both endpoint sites and the whole swept corridor are checked again every
     * tick, including the path back to the authoritative starting cell.
     */
    CitizenEntity movable(UUID citizen, UUID settlement, CitizenStepMotion motion, int tick) {
        var from = motion.startRest();
        var expected = motion.sample(tick).ok().toOptional().orElseThrow();
        if (!current() || (transportOnly && (motion.scaffold() || motion.terrain()))
                || !authorized.test(citizen, from)) {
            return null;
        }
        var existing = level.getEntityInAnyDimension(citizen);
        if (!(existing instanceof CitizenEntity projection) || !projection.belongsToProjection(settlement)
                || projection.level() != level || !projection.isAlive()
                || !atSample(projection, expected)) {
            return null;
        }
        boolean clear = motion.scaffold() ? clearsScaffoldMotion(settlement, projection, motion,
                new CitizenFootSupport.Feet(expected.x(), expected.y(), expected.z()))
                : motion.terrain() ? clearsTerrainMotion(projection, motion, expected)
                : clearsFlatMotion(settlement, projection, motion, expected);
        if (!clear) return null;
        return current() && authorized.test(citizen, from)
                && level.getEntityInAnyDimension(citizen) == projection
                && projection.isAlive() && atSample(projection, expected) ? projection : null;
    }

    private boolean clearsFlatMotion(UUID settlement, CitizenEntity projection, CitizenStepMotion motion,
            CitizenStepMotion.Sample sample) {
        if (site(settlement, motion.startRest()) != CitizenProjectionBatch.Site.READY
                || site(settlement, motion.endRest()) != CitizenProjectionBatch.Site.READY) return false;
        var current = new CitizenFootSupport.Feet(sample.x(), sample.y(), sample.z());
        var box = projection.getBoundingBox();
        var start = relative(box, current, motion.startRest().feet());
        var end = relative(box, current, motion.endRest().feet());
        var swept = start.minmax(end);
        return (!transportOnly || permittedExtent(territory, swept))
                && level.noCollision(projection, swept)
                && level.getEntities(projection, swept, candidate -> !(candidate instanceof ItemEntity)).isEmpty();
    }

    private static boolean atSample(CitizenEntity projection, CitizenStepMotion.Sample sample) {
        return projection.getX() == sample.x() && projection.getY() == sample.y()
                && projection.getZ() == sample.z();
    }

    /** Existing projections grow only while the whole adult collision envelope is safe.
     * The site contract already verifies the loaded neighborhood.
     */
    void refreshAppearance(CitizenEntity entity, UUID settlement, Rest rest) {
        var point = rest.point();
        UUID citizen = entity.getUUID();
        if (transportOnly || !current() || !authorized.test(citizen, rest)
                || identity(citizen, settlement, rest) != CitizenProjectionBatch.Identity.MATCHING
                || site(settlement, rest) != CitizenProjectionBatch.Site.READY) return;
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
            entity.applyAppearance(appearance, wardrobe(citizen, point));
        });
    }

    /** Called on the owner thread. Work context is live; personal means remain unknown. */
    private CitizenWardrobe.Context wardrobe(UUID citizen, BlockPoint point) {
        float temperature = level.getBiome(block(point)).value().getBaseTemperature();
        return new CitizenWardrobe.Context(CitizenWardrobe.climate(temperature),
                requireNonNull(occupations.apply(citizen)), CitizenWardrobe.Means.UNKNOWN);
    }

    /** Propose a loaded replacement only after the recorded pose is confirmed to be blocked. */
    Option<Rest> recoveryRest(UUID citizen, UUID settlement, Rest expected, CitizenEntity existing,
            Predicate<BlockPoint> occupied) {
        if (transportOnly || !ExperimentalFeatures.enabled() || !current() || !authorized.test(citizen, expected)) return none();
        var originalSite = site(settlement, expected);
        if (originalSite == CitizenProjectionBatch.Site.UNAVAILABLE) return none();
        var body = existing == null ? prepareProjection(citizen, settlement, expected.point()) : existing;
        if (originalSite == CitizenProjectionBatch.Site.READY && clearsRestBox(body, expected)) return none();

        return CitizenSpawnSearch.nearestRest(territory, expected, cell -> {
            if (occupied.test(cell)) return none();
            return routeSupport(territory, cell).andThen(support -> {
                double offset = support.offset() * CitizenPosition.REST_UNITS_PER_BLOCK;
                if (offset != Math.rint(offset)) return none();
                var rest = new Rest(cell, (int) offset);
                boolean ready = existing == null
                        ? site(settlement, rest) == CitizenProjectionBatch.Site.READY && clearsRestBox(body, rest)
                        : canSettleInPlace(existing, settlement, expected, rest);
                return ready ? some(rest) : none();
            });
        });
    }

    /** Checks an in-place correction without destroying the bound projection. */
    boolean canSettleInPlace(CitizenEntity entity, UUID settlement, Rest expected, Rest destination) {
        UUID citizen = entity.getUUID();
        if (!current() || !entity.isAlive() || entity.level() != level || !entity.belongsToProjection(settlement)
                || level.getEntityInAnyDimension(citizen) != entity || !authorized.test(citizen, expected)) {
            return false;
        }
        var position = entity.blockPosition();
        var currentCell = new BlockPoint(position.getX(), position.getY(), position.getZ());
        if (!loadedNeighborhood(currentCell) || site(settlement, destination) != CitizenProjectionBatch.Site.READY) {
            return false;
        }
        var feet = new CitizenFootSupport.Feet(entity.getX(), entity.getY(), entity.getZ());
        var box = entity.getBoundingBox();
        return clearExtent(territory, entity, box.minmax(relative(box, feet, destination.feet())));
    }

    /** Must follow an admitted owner-thread correction, with no deferred work between. */
    static void settleInPlace(CitizenEntity entity, Rest destination) {
        var feet = destination.feet();
        if (!atFeet(entity, feet)) {
            entity.snapTo(feet.x(), feet.y(), feet.z(), entity.getYRot(), entity.getXRot());
        }
        entity.stopStepVisual();
    }

    private boolean clearsRestBox(CitizenEntity entity, Rest rest) {
        var current = new CitizenFootSupport.Feet(entity.getX(), entity.getY(), entity.getZ());
        return clearExtent(territory, entity, relative(entity.getBoundingBox(), current, rest.feet()));
    }

    private CitizenEntity prepareProjection(UUID citizen, UUID settlement, BlockPoint point) {
        var entity = new CitizenEntity(CitizenEntities.type(), level);
        entity.setUUID(citizen);
        if (!entity.bindProjection(settlement, familyLookup)) return null;
        appearances.apply(citizen).inspect(appearance -> entity.applyAppearance(appearance, wardrobe(citizen, point)));
        entity.setNoGravity(true);
        return entity;
    }

    @Override
    public boolean createIfAbsent(UUID citizen, UUID settlement, Rest rest) {
        var point = rest.point();
        if (transportOnly || !current() || !authorized.test(citizen, rest)
                || identity(citizen, settlement, rest) != CitizenProjectionBatch.Identity.ABSENT
                || site(settlement, rest) != CitizenProjectionBatch.Site.READY) {
            return false;
        }
        var entity = prepareProjection(citizen, settlement, point);
        if (entity == null) return false;
        float yaw = arrivals.yawAt(citizen, settlement, point);
        var feet = rest.feet();
        entity.snapTo(feet.x(), feet.y(), feet.z(), yaw, 0.0F);
        entity.setYBodyRot(yaw);
        entity.setYHeadRot(yaw);
        if ((rest.offset() != 0 && !permittedExtent(territory, entity.getBoundingBox())) || !level.noCollision(entity)
                || !level.getEntities(entity, entity.getBoundingBox(), candidate -> true).isEmpty()) {
            return false;
        }
        return current() && atFeet(entity, feet) && authorized.test(citizen, rest)
                && identity(citizen, settlement, rest) == CitizenProjectionBatch.Identity.ABSENT
                && site(settlement, rest) == CitizenProjectionBatch.Site.READY
                && level.addFreshEntity(entity);
    }
}
