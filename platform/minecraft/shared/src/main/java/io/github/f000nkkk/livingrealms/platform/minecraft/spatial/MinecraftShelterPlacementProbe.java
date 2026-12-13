package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSelectedApproach;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkStand;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.Rest;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenRouteTask;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.StorageStockSnapshot;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Loaded-only admission and experimental native placement bridge.
 * Initial capability deliberately admits only a single ordinary stack in
 * an explicitly authorized unlocked vanilla barrel and a stateless block.
 * The write path is not a standalone capability; the host must establish
 * durable intent, exclusive access and platform-specific protection admission.
 */
final class MinecraftShelterPlacementProbe {

    enum Failure { DENIED, UNAVAILABLE, WORKER, TARGET, COST, SOURCE, STOCK, STALE_INTENT }
    sealed interface ReservationFailure permits StockAdmission, CostAdmissionRejected, FoundationRejected, StockCaptureRejected,
            AvailabilityRejected, WorkRejected {}
    enum StockAdmission implements ReservationFailure { DENIED, UNAVAILABLE, SOURCE, WORKER, SITE }
    record CostAdmissionRejected(PlacementMaterialDemand.Failure cause) implements ReservationFailure {}
    record FoundationRejected(ShelterSiteSearch.Failure cause) implements ReservationFailure {}
    record StockCaptureRejected(MinecraftStorageSnapshots.Failure cause) implements ReservationFailure {}
    record AvailabilityRejected(PlacementMaterialAvailability.Failure cause) implements ReservationFailure {}
    record WorkRejected(ShelterWorkReservations.Failure cause) implements ReservationFailure {}
    private record MaterialInputs(ShelterMaterialRequirements requirements, StorageStockSnapshot stock) {}

    private static final int CHUNK_BLOCKS = 16;
    private static final int BARREL_SLOTS = 27;

    private final ServerLevel level;
    private final ServerPlayer player;
    private final Cuboid territory;
    private final Predicate<ShelterConstructionOrder.Step> approved;
    private final Predicate<BlockPoint> extractionAuthorized;
    private final Option<MinecraftCitizenProjection> projection;

    MinecraftShelterPlacementProbe(ServerLevel level, ServerPlayer player, Cuboid territory,
            Predicate<ShelterConstructionOrder.Step> approved, Predicate<BlockPoint> extractionAuthorized) {
        this(level, player, territory, approved, extractionAuthorized, none());
    }

    /** Borrow the same currently authorized resident projection as the movement owner. */
    MinecraftShelterPlacementProbe(ServerLevel level, ServerPlayer player, Cuboid territory,
            Predicate<ShelterConstructionOrder.Step> approved, Predicate<BlockPoint> extractionAuthorized,
            Option<MinecraftCitizenProjection> projection) {
        this.level = requireNonNull(level);
        this.player = requireNonNull(player);
        this.territory = requireNonNull(territory);
        this.approved = requireNonNull(approved);
        this.extractionAuthorized = requireNonNull(extractionAuthorized);
        this.projection = requireNonNull(projection);
    }

    private static BlockPos position(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    private LevelChunk loaded(BlockPoint point) {
        if (point.y() < level.getMinY() || (long) point.y() >= (long) level.getMinY() + level.getHeight()) return null;
        return level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), CHUNK_BLOCKS),
                Math.floorDiv(point.z(), CHUNK_BLOCKS));
    }

    private boolean permitted(BlockPoint point) {
        var pos = position(point);
        return territory.contains(point) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos);
    }

    /**
     * Explicit experimental handoff for a trusted host owning the work domain.
     * The caller authenticates the order, settlement, exact plan, approval
     * revision, and stock source, retaining source authority across the order.
     * Costs are resolved here through the same native registry checks as later
     * placement; a caller cannot reserve a plan at a different price.
     * This only records the bounded logical claim: no journal, block write,
     * stock withdrawal, automatic startup or guarantee of later placement.
     */
    Result<ShelterConstructionOrder.Progress, ReservationFailure> reserveFromBarrel(ShelterWorkReservations work,
            UUID order, UUID settlement, UUID worker, Revision approval, MaterializedShelter plan,
            BlockPoint source, MemoryBudget budget) {
        requireNonNull(work);
        requireNonNull(order);
        requireNonNull(settlement);
        return materialInputs(settlement, worker, plan, source, budget)
                .andThen(input -> work.reserve(order, settlement, worker, approval, MinecraftRealmZones.dimension(level),
                        input.requirements(), input.stock()).<ReservationFailure>mapErr(WorkRejected::new));
    }

    /**
     * Read-only demand for all permanent blocks of an exact materialized plan.
     * Uses the same loaded, authorized barrel and native costs as reservation,
     * less the claims already known to the shared work domain. This is not a
     * stock hold, route approval or guarantee that quantities remain available.
     */
    Result<List<PlacementMaterialAvailability.Line>, ReservationFailure> inspectMaterials(
            ShelterWorkReservations work, UUID settlement, UUID worker, MaterializedShelter plan,
            BlockPoint source, MemoryBudget budget) {
        requireNonNull(work);
        return materialInputs(settlement, worker, plan, source, budget).andThen(input ->
                PlacementMaterialAvailability.compare(input.requirements().demand(), item ->
                        input.stock().available(item).map(count -> count < 0 ? count
                                : Math.max(0, count - work.reserved(item))))
                        .<ReservationFailure>mapErr(AvailabilityRejected::new));
    }

    /**
     * Read-only physical quantities for the player-visible checklist. No worker,
     * site approval, stock claim or permission to extract is inferred.
     */
    Result<List<PlacementMaterialAvailability.Line>, ReservationFailure> inspectBarrel(
            ShelterMaterialRequirements requirements, BlockPoint source, MemoryBudget budget) {
        requireNonNull(requirements);
        return inspectBarrel(requirements.demand(), source, budget);
    }

    Result<List<PlacementMaterialAvailability.Line>, ReservationFailure> inspectBarrel(
            List<PlacementMaterialDemand.ItemCount> demand, BlockPoint source, MemoryBudget budget) {
        requireNonNull(demand);
        return captureStock(source, budget).andThen(
                stock -> PlacementMaterialAvailability.compare(demand, stock::available)
                        .<ReservationFailure>mapErr(AvailabilityRejected::new));
    }

    private Result<MaterialInputs, ReservationFailure> materialInputs(UUID settlement, UUID worker,
            MaterializedShelter plan, BlockPoint source, MemoryBudget budget) {
        requireNonNull(settlement);
        requireNonNull(worker);
        requireNonNull(plan);
        requireNonNull(source);
        requireNonNull(budget);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread()
                || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return err(StockAdmission.DENIED);
        }
        var bounds = plan.bounds();
        if (!permitted(bounds.min()) || !permitted(bounds.max()) || bounds.contains(source)) {
            return err(StockAdmission.SITE);
        }
        if (!(level.getEntityInAnyDimension(worker) instanceof CitizenEntity citizen)
                || citizen.level() != level || !citizen.isAlive() || !citizen.belongsToProjection(settlement)) {
            return err(StockAdmission.WORKER);
        }
        return captureStock(source, budget).andThen(stock ->
                ShelterSiteSearch.checkFoundation(plan, territory, this::foundationCell)
                        .<ReservationFailure>mapErr(FoundationRejected::new)
                        .andThen(ignored -> ShelterMaterialRequirements
                                .resolve(plan, MinecraftPlacementMaterials::resolve, budget)
                                .<ReservationFailure>mapErr(CostAdmissionRejected::new))
                        .map(requirements -> new MaterialInputs(requirements, stock)));
    }

    private ShelterSiteSearch.Observation foundationCell(BlockPoint point) {
        if (!permitted(point)) {
            return ShelterSiteSearch.Observation.BLOCKED;
        }
        var chunk = loaded(point);
        if (chunk == null) {
            return ShelterSiteSearch.Observation.UNAVAILABLE;
        }
        var state = chunk.getBlockState(position(point));
        return MinecraftCitizenSpawnProbe.isSupport(state.getBlock()) && state.getFluidState().isEmpty()
                ? ShelterSiteSearch.Observation.SUPPORT : ShelterSiteSearch.Observation.BLOCKED;
    }

    /**
     * Read one exact, authorized source for a logical shelter reservation.
     * Use the same physical source rules as placement preflight and return
     * only a detached LRMS-budgeted snapshot, never a container reference.
     * A missing, locked or unavailable barrel is not known zero stock.
     * Consumption still requires fresh exact-slot and native write admission.
     */
    private Result<StorageStockSnapshot, ReservationFailure> captureStock(BlockPoint source, MemoryBudget budget) {
        requireNonNull(source);
        requireNonNull(budget);
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator()
                || !player.mayBuild() || !permitted(source) || !extractionAuthorized.test(source)) {
            return err(StockAdmission.DENIED);
        }
        var chunk = loaded(source);
        if (chunk == null) {
            return err(StockAdmission.UNAVAILABLE);
        }
        var barrel = ordinaryBarrel(chunk, position(source), level);
        if (barrel == null) {
            return err(StockAdmission.SOURCE);
        }
        return MinecraftStorageSnapshots.capture(barrel, budget)
                .<ReservationFailure>mapErr(StockCaptureRejected::new)
                .map(stock -> stock.snapshot());
    }

    record WorkRoute(ShelterWorkReservations.RoutingTarget target, CitizenRouteTask route) {}

    /** Exact selected stage. The caller must retain this handle through motion arrival. */
    record SelectedWorkRoute(ShelterSelectedApproach selected, int ordinal,
            ShelterSelectedApproach.Approach approach, CitizenRouteTask route) {}

    /** Read actual terrain to reach only the independently selected stance, never an alternative. */
    Option<SelectedWorkRoute> selectedWorkStand(ShelterWorkReservations work, ShelterSelectedApproach selected,
            int ordinal, Set<BlockPoint> occupied, MemoryBudget routeBudget) {
        requireNonNull(selected);
        requireNonNull(occupied);
        requireNonNull(routeBudget);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread()
                || player.level() != level || player.isSpectator() || !player.mayBuild()) return none();
        var proposal = selected.next(work, ordinal, MinecraftRealmZones.dimension(level)).ok();
        if (proposal.isNone()) return none();
        var approach = proposal.toOptional().orElseThrow();
        var step = approach.target().pending().step();
        var stance = approach.stance();
        if (!(level.getEntityInAnyDimension(step.worker()) instanceof CitizenEntity citizen)
                || citizen.level() != level || !citizen.isAlive() || !citizen.belongsToProjection(step.settlement())
                || !approved.test(step) || !permitted(step.cell().point()) || !permitted(approach.refuge())
                || occupied.contains(stance) || !usableWorkStand(citizen, stance, new MinecraftCitizenSpawnProbe(level))) {
            return none();
        }
        var p = citizen.blockPosition();
        var feet = new BlockPoint(p.getX(), p.getY(), p.getZ());
        var walk = new MinecraftCitizenPathProbe(level, player, occupied);
        var shaft = projection.map(adapter -> shaftReader(adapter, step.worker(), step.settlement(),
                feet, occupied, none()));
        var route = shaft.match(
                reader -> CitizenPathSearch.findWithScaffolding(territory, feet, stance, routeBudget, walk, reader),
                () -> CitizenPathSearch.find(territory, feet, stance, routeBudget, walk));
        return route.ok()
                .map(found -> new SelectedWorkRoute(selected, ordinal, approach, CitizenRouteTask.start(feet, stance)));
    }

    /** Recheck selected identity, the live cursor, exact committed feet and current escape path. */
    Option<ShelterWorkReservations.PendingStep> arrivedAtSelectedWork(ShelterWorkReservations work,
            SelectedWorkRoute proposal, BlockPoint committedFeet, Set<BlockPoint> occupied, MemoryBudget routeBudget) {
        requireNonNull(proposal);
        requireNonNull(committedFeet);
        requireNonNull(occupied);
        requireNonNull(routeBudget);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread()
                || player.level() != level || player.isSpectator() || !player.mayBuild()
                || !proposal.route().goal().equals(committedFeet)
                || !proposal.approach().stance().equals(committedFeet) || occupied.contains(committedFeet)) return none();
        var current = proposal.selected().next(work, proposal.ordinal(), MinecraftRealmZones.dimension(level)).ok();
        if (!current.isSomeAnd(proposal.approach()::equals)) return none();
        var approach = proposal.approach();
        var step = approach.target().pending().step();
        if (!(level.getEntityInAnyDimension(step.worker()) instanceof CitizenEntity citizen)
                || citizen.level() != level || !citizen.isAlive() || !citizen.belongsToProjection(step.settlement())
                || !citizen.blockPosition().equals(position(committedFeet)) || !approved.test(step)
                || !permitted(step.cell().point())
                || !usableWorkStand(citizen, committedFeet, new MinecraftCitizenSpawnProbe(level))
                || !canRetreat(step.worker(), step.settlement(), committedFeet, step.cell().point(),
                        new Retreat(approach.refuge(), occupied, routeBudget))) return none();
        return work.arrivedAtWork(approach.target(), step.worker(), step.approval(),
                MinecraftRealmZones.dimension(level), committedFeet).ok();
    }

    /** Route proposal from the exact live reservation, never a caller-selected cell index. */
    Option<WorkRoute> workStand(ShelterWorkReservations work, UUID order, UUID worker, Revision approval,
            Set<BlockPoint> logicallyOccupied, MemoryBudget routeBudget) {
        requireNonNull(work);
        requireNonNull(order);
        requireNonNull(worker);
        requireNonNull(approval);
        requireNonNull(logicallyOccupied);
        requireNonNull(routeBudget);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread()
                || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return none();
        }
        var target = work.routingTarget(order, worker, approval, MinecraftRealmZones.dimension(level));
        if (target.isErr()) return none();
        var proposal = target.ok().toOptional().orElseThrow();
        var step = proposal.pending().step();
        if (!(level.getEntityInAnyDimension(worker) instanceof CitizenEntity citizen)
                || citizen.level() != level || !citizen.isAlive() || !citizen.belongsToProjection(step.settlement())
                || !approved.test(step)) return none();
        var cell = step.cell();
        if (!permitted(cell.point())) return none();
        var workerPosition = citizen.blockPosition();
        var feet = new BlockPoint(workerPosition.getX(), workerPosition.getY(), workerPosition.getZ());
        var terrain = new MinecraftCitizenSpawnProbe(level);
        var candidates = ShelterWorkStand.availableRouteCells(cell.point(), feet, proposal.footprint(), territory,
                stand -> !logicallyOccupied.contains(stand) && usableWorkStand(citizen, stand, terrain));
        if (candidates.isEmpty()) return none();
        return CitizenPathSearch.findAny(territory, feet, candidates, routeBudget,
                new MinecraftCitizenPathProbe(level, player, logicallyOccupied))
                .ok().map(route -> new WorkRoute(proposal, CitizenRouteTask.start(feet, route.goal())));
    }

    /**
     * Explicit handoff after the existing motion owner has committed arrival.
     * Both the logical and the current native position must match the original
     * goal. A returned pending step still requires the separate journal/stock
     * or clearance protocol; this method never places or debits a block.
     */
    Option<ShelterWorkReservations.PendingStep> arrivedAtWork(ShelterWorkReservations work,
            WorkRoute proposal, BlockPoint committedFeet, Set<BlockPoint> logicallyOccupied) {
        requireNonNull(work);
        requireNonNull(proposal);
        requireNonNull(committedFeet);
        requireNonNull(logicallyOccupied);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread()
                || player.level() != level || player.isSpectator() || !player.mayBuild()
                || !proposal.route().goal().equals(committedFeet)
                || logicallyOccupied.contains(committedFeet)) return none();
        var target = proposal.target();
        var step = target.pending().step();
        var pending = work.arrivedAtWork(target, step.worker(), step.approval(),
                MinecraftRealmZones.dimension(level), committedFeet);
        if (pending.isErr()) return none();
        if (!(level.getEntityInAnyDimension(step.worker()) instanceof CitizenEntity citizen)
                || citizen.level() != level || !citizen.isAlive()
                || !citizen.belongsToProjection(step.settlement())
                || !citizen.blockPosition().equals(position(committedFeet))
                || !approved.test(step) || !permitted(step.cell().point())) return none();
        // Recheck the footprint and every stand constraint, not merely reach.
        var stands = ShelterWorkStand.availableRouteCells(step.cell().point(), committedFeet,
                target.footprint(), territory, point -> point.equals(committedFeet)
                        && usableWorkStand(citizen, point, new MinecraftCitizenSpawnProbe(level)));
        return stands.contains(committedFeet) ? pending.ok() : none();
    }

    private boolean usableWorkStand(CitizenEntity citizen, BlockPoint stand, MinecraftCitizenSpawnProbe terrain) {
        if (stand.y() == Integer.MIN_VALUE || stand.y() == Integer.MAX_VALUE) return false;
        var head = new BlockPoint(stand.x(), stand.y() + 1, stand.z());
        var floor = new BlockPoint(stand.x(), stand.y() - 1, stand.z());
        if (!permitted(stand) || !permitted(head) || !permitted(floor)
                || terrain.readWorkStand(stand) != CitizenSpawnSearch.Observation.CANDIDATE) return false;
        var bounds = new AABB(stand.x(), stand.y(), stand.z(), stand.x() + 1.0, stand.y() + 2.0, stand.z() + 1.0);
        return level.getEntities(citizen, bounds, entity -> !entity.isRemoved()).isEmpty();
    }

    Result<ShelterPlacementIntent, Failure> prepare(ShelterWorkReservations.PendingStep pending,
            BlockPoint standing, BlockPoint source) {
        return prepareSlots(pending, standing, source, 0, BARREL_SLOTS);
    }

    /** Recheck the journal's exact slot; never substitute a different eligible stack. */
    Result<ShelterPlacementIntent, Failure> revalidate(ShelterPlacementIntent expected,
            ShelterWorkReservations.PendingStep pending, BlockPoint standing) {
        requireNonNull(expected);
        if (!level.getServer().isSameThread()) return err(Failure.DENIED);
        if (expected.slot() >= BARREL_SLOTS || !expected.matches(pending, MinecraftRealmZones.dimension(level))) {
            return err(Failure.STALE_INTENT);
        }
        var fresh = prepareSlots(pending, standing, expected.source(), expected.slot(), expected.slot() + 1);
        if (fresh.isErr()) return fresh;
        return fresh.ok().toOptional().orElseThrow().equals(expected) ? fresh : err(Failure.STALE_INTENT);
    }

    /** The host supplies a known refuge outside the work area and current logical occupancy. */
    record Retreat(BlockPoint refuge, Set<BlockPoint> occupied, MemoryBudget budget, boolean construction,
            List<BlockPoint> witness) {
        Retreat(BlockPoint refuge, Set<BlockPoint> occupied, MemoryBudget budget) {
            this(refuge, occupied, budget, false, List.of());
        }

        Retreat(BlockPoint refuge, Set<BlockPoint> occupied, MemoryBudget budget, boolean construction) {
            this(refuge, occupied, budget, construction, List.of());
        }

        Retreat {
            requireNonNull(refuge);
            requireNonNull(occupied);
            requireNonNull(budget);
            witness = List.copyOf(witness);
            if (witness.size() > CitizenRouteTask.MAX_STEPS + 1) throw new IllegalArgumentException("Retreat witness too long");
        }
    }

    private record RetreatEdges(CitizenPathSearch.Reader walk, Option<CitizenPathSearch.Reader> shaft) {}

    boolean canRetreat(UUID worker, BlockPoint standing, BlockPoint placing, Retreat retreat) {
        return canRetreat(worker, none(), standing, placing, retreat);
    }

    boolean canRetreat(UUID worker, UUID settlement, BlockPoint standing, BlockPoint placing, Retreat retreat) {
        return canRetreat(worker, some(settlement), standing, placing, retreat);
    }

    private boolean canRetreat(UUID worker, Option<UUID> settlement, BlockPoint standing,
            BlockPoint placing, Retreat retreat) {
        var edges = retreatEdges(worker, settlement, standing, placing, retreat).toOptional();
        if (edges.isEmpty()) return false;
        var path = edges.orElseThrow();
        if (!retreat.witness().isEmpty()) return verifyRetreatWitness(standing, placing, retreat, path);
        return path.shaft().match(reader -> ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                        territory, standing, retreat.refuge(), placing, retreat.budget(), path.walk(), reader, retreat.construction()),
                () -> ShelterWorkStand.canRetreatAfterPlacement(
                        territory, standing, retreat.refuge(), placing, retreat.budget(), path.walk()));
    }

    /** A single deterministic corridor, verified without a graph search. */
    List<BlockPoint> directRetreat(UUID worker, UUID settlement, BlockPoint standing, BlockPoint placing,
            Retreat retreat) {
        var refuge = retreat.refuge();
        long distance = Math.abs((long) standing.x() - refuge.x()) + Math.abs((long) standing.z() - refuge.z());
        if (standing.y() != refuge.y() || distance > CitizenRouteTask.MAX_STEPS) return List.of();
        var proof = new Retreat(refuge, retreat.occupied(), retreat.budget(), true,
                straightCorridor(standing, refuge, (int) distance, true));
        if (canRetreat(worker, settlement, standing, placing, proof)) return proof.witness();
        if (standing.x() == refuge.x() || standing.z() == refuge.z()) return List.of();
        proof = new Retreat(refuge, retreat.occupied(), retreat.budget(), true,
                straightCorridor(standing, refuge, (int) distance, false));
        return canRetreat(worker, settlement, standing, placing, proof) ? proof.witness() : List.of();
    }

    private static List<BlockPoint> straightCorridor(BlockPoint start, BlockPoint end, int distance, boolean xFirst) {
        var proof = new java.util.ArrayList<BlockPoint>(distance + 1);
        proof.add(start);
        while (!proof.getLast().equals(end)) {
            var from = proof.getLast();
            int dx = Integer.compare(end.x(), from.x());
            int dz = Integer.compare(end.z(), from.z());
            var next = xFirst ? (dx == 0 ? new BlockPoint(from.x(), from.y(), from.z() + dz)
                    : new BlockPoint(from.x() + dx, from.y(), from.z()))
                    : (dz == 0 ? new BlockPoint(from.x() + dx, from.y(), from.z())
                    : new BlockPoint(from.x(), from.y(), from.z() + dz));
            proof.add(next);
        }
        return proof;
    }

    /** A bounded mixed-height escape along actual planned scaffold columns. */
    List<BlockPoint> scaffoldRetreat(UUID worker, UUID settlement, BlockPoint standing, BlockPoint placing,
            Retreat retreat, List<RealmScaffoldClaim.Installation> installed) {
        if (standing.y() == retreat.refuge().y()) return directRetreat(worker, settlement, standing, placing, retreat);
        var edges = retreatEdges(worker, some(settlement), standing, placing, retreat).toOptional();
        if (edges.isEmpty() || edges.orElseThrow().shaft().isNone()) return List.of();
        var refuge = retreat.refuge();
        var candidates = new java.util.LinkedHashSet<BlockPoint>();
        candidates.add(standing);
        for (var claim : installed) {
            var column = claim.position();
            candidates.add(new BlockPoint(column.getX(), standing.y(), column.getZ()));
        }
        for (var column : candidates) {
            for (int axis = 0; axis < 2; axis++) {
                var witness = ScaffoldRetreatCorridor.via(standing, column, refuge, axis == 0);
                if (witness.isEmpty()) continue;
                var verified = new Retreat(refuge, retreat.occupied(), retreat.budget(), true, witness);
                if (verifyRetreatWitness(standing, placing, verified, edges.orElseThrow())) return verified.witness();
            }
        }
        return List.of();
    }

    boolean captureRetreat(io.github.f000nkkk.livingrealms.core.settlement.ConstructionRetreatSnapshot capture,
            UUID worker, UUID settlement, BlockPoint placing, Retreat retreat) {
        if (!(level.getEntityInAnyDimension(worker) instanceof CitizenEntity citizen) || !citizen.isAlive()
                || citizen.level() != level || !citizen.belongsToProjection(settlement)) {
            capture.cancel();
            return false;
        }
        var path = new MinecraftCitizenPathProbe(level, player, retreat.occupied());
        var bodies = new MinecraftShelterBuildSnapshot.NativeOccupancy();
        if (!bodies.capture(level, citizen, capture.area())) {
            capture.cancel();
            return false;
        }
        return capture.capture(cell -> {
            if (obstructsRetreatCell(placing, cell) || path.standing(cell) != CitizenPathSearch.Edge.PASSABLE) return false;
            var target = position(cell);
            return !bodies.intersects(target) && !bodies.intersects(target.above());
        });
    }

    private boolean verifyRetreatWitness(BlockPoint standing, BlockPoint placing, Retreat retreat, RetreatEdges edges) {
        var witness = retreat.witness();
        if (!retreat.construction() || !standing.equals(witness.getFirst()) || !retreat.refuge().equals(witness.getLast())
                || obstructsRetreatCell(placing, standing)) return false;
        for (int i = 1; i < witness.size(); i++) {
            var from = witness.get(i - 1);
            var to = witness.get(i);
            if (!territory.contains(to) || to.y() <= territory.min().y() || to.y() >= territory.max().y()
                    || obstructsRetreatCell(placing, to)) return false;
            var step = from.x() == to.x() && from.z() == to.z() ? edges.shaft() : some(edges.walk());
            if (!step.isSomeAnd(reader -> reader.read(from, to) == CitizenPathSearch.Edge.PASSABLE)) return false;
        }
        return true;
    }

    private static boolean obstructsRetreatCell(BlockPoint placing, BlockPoint feet) {
        long offset = (long) placing.y() - feet.y();
        return placing.x() == feet.x() && placing.z() == feet.z() && offset >= 0 && offset <= 1;
    }

    private Option<RetreatEdges> retreatEdges(UUID worker, Option<UUID> settlement, BlockPoint standing,
            BlockPoint placing, Retreat retreat) {
        if (!level.getServer().isSameThread() || retreat.occupied().contains(standing)
                || !(level.getEntityInAnyDimension(worker) instanceof CitizenEntity citizen)
                || citizen.level() != level || !citizen.isAlive()
                || !citizen.blockPosition().equals(position(standing))) return none();
        var path = new MinecraftCitizenPathProbe(level, player, retreat.occupied());
        CitizenPathSearch.Reader walk = (from, to) -> {
            var edge = path.read(from, to);
            if (edge != CitizenPathSearch.Edge.PASSABLE) return edge;
            var body = new AABB(to.x(), to.y(), to.z(), to.x() + 1.0, to.y() + 2.0, to.z() + 1.0);
            return level.getEntities(citizen, body, entity -> !entity.isRemoved()).isEmpty()
                    ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        };
        var shaft = settlement.andThen(id -> projection.map(adapter ->
                shaftReader(adapter, worker, id, standing, retreat.occupied(), some(placing))));
        return some(new RetreatEdges(walk, shaft));
    }

    private static CitizenPathSearch.Reader shaftReader(MinecraftCitizenProjection adapter, UUID worker,
            UUID settlement, BlockPoint standing, Set<BlockPoint> occupied, Option<BlockPoint> proposedSolid) {
        var origin = new Rest(standing, 0);
        return (from, to) -> occupied.contains(to) ? CitizenPathSearch.Edge.BLOCKED
                : adapter.scaffoldEdge(worker, settlement, origin, from, to, proposedSolid);
    }

    record ScaffoldInstall(ShelterScaffoldOrder order, ShelterScaffoldOrder.Checkpoint before,
            ShelterScaffoldOrder.Prepared prepared, ShelterPlacementJournal.ScaffoldInstallPermit permit,
            List<RealmScaffoldClaim.Installation> installed) {
        ScaffoldInstall {
            requireNonNull(order);
            requireNonNull(before);
            requireNonNull(prepared);
            requireNonNull(permit);
            requireNonNull(installed);
            if (installed.size() != before.progress().installed() || installed.size() > order.supportCount()) {
                throw new IllegalArgumentException("Invalid scaffold proof prefix");
            }
            installed = List.copyOf(installed);
            for (int i = 0; i < installed.size(); i++) {
                var claim = installed.get(i);
                if (!claim.order().equals(order.identity().order())
                        || !claim.position().equals(position(order.installPoint(i))) || claim.token().equals(permit.token())) {
                    throw new IllegalArgumentException("Scaffold proof does not match the ordered prefix");
                }
                for (int j = 0; j < i; j++) {
                    if (installed.get(j).token().equals(claim.token())) {
                        throw new IllegalArgumentException("Repeated scaffold claim token");
                    }
                }
            }
        }

        boolean matchesInstalled(java.util.function.Function<BlockPos,
                java.util.Optional<RealmScaffoldClaim.Installation>> observed) {
            for (var claim : installed) {
                if (observed.apply(claim.position()).filter(claim::equals).isEmpty()) return false;
            }
            return true;
        }
    }

    /**
     * Native effect of a selected scaffold install. Scaffolds are free tools.
     * The host retains the durable pending intent, exclusive work admission
     * and third-party protection. APPLIED is only an observed live block.
     */
    ShelterWorkReservations.NativeOutcome applyScaffoldInstall(ScaffoldInstall request, Retreat retreat,
            Predicate<ScaffoldInstall> heldInstall) {
        requireNonNull(request);
        requireNonNull(retreat);
        requireNonNull(heldInstall);
        var order = request.order();
        var id = order.identity();
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread() || player.level() != level
                || player.isSpectator() || !player.mayBuild() || !id.dimension().equals(MinecraftRealmZones.dimension(level))
                || !order.refuge().equals(retreat.refuge())
                || !request.permit().matches(order, request.before(), request.prepared(), territory)
                || !heldInstall.test(request) || !matchesAnchoredInstallations(request.installed())) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        var pending = order.pendingInstallation(request.before(), request.prepared());
        if (pending.isNone()) return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        var action = pending.toOptional().orElseThrow();
        var from = action.stance();
        var point = action.point();
        var target = position(point);
        var claim = new RealmScaffoldClaim.Installation(id.order(), request.permit().token(), target);
        return placeClaimedScaffold(id.worker(), id.settlement(), from, point, claim, retreat);
    }

    /** Rebuild an empty confirmed support, never claim a replacement placed by someone else. */
    ShelterWorkReservations.NativeOutcome restoreConfirmedScaffold(MinecraftStarterApproval.ConfirmedScaffold proof,
            int ordinal, BlockPoint from, Retreat retreat) {
        var order = proof.request().order();
        var id = order.identity();
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread() || player.level() != level
                || player.isSpectator() || !player.mayBuild() || !id.dimension().equals(MinecraftRealmZones.dimension(level))
                || !order.refuge().equals(retreat.refuge()) || ordinal < 0 || ordinal >= proof.installed()) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        var claim = proof.claims().get(ordinal);
        var pos = claim.position();
        var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        if (!clearedScaffoldPosition(point)) return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        return placeClaimedScaffold(id.worker(), id.settlement(), from, point, claim, retreat);
    }

    /** A candidate which reaches this same target without standing in the proposed solid. */
    boolean canWorkFrom(BlockPoint from, BlockPoint target, UUID workerId, UUID settlement) {
        return StarterBuildStall.RepairApproach.reach(from, target) && !obstructsRetreatCell(target, from)
                && !(from.x() == target.x() && from.z() == target.z() && from.y() > target.y())
                && level.getEntityInAnyDimension(workerId) instanceof CitizenEntity worker
                && worker.level() == level && worker.isAlive() && worker.belongsToProjection(settlement)
                && usableWorkStand(worker, from, new MinecraftCitizenSpawnProbe(level)) && scaffoldFaceAccess(from, target, true);
    }

    /** Check an alternate stance without assuming the worker already stands there. */
    boolean canReachRepairFrom(BlockPoint from, BlockPoint target, UUID workerId, UUID settlement) {
        return StarterBuildStall.RepairApproach.reach(from, target)
                && !(from.x() == target.x() && from.z() == target.z() && from.y() > target.y())
                && level.getEntityInAnyDimension(workerId) instanceof CitizenEntity worker
                && worker.level() == level && worker.isAlive() && worker.belongsToProjection(settlement)
                && usableWorkStand(worker, from, new MinecraftCitizenSpawnProbe(level)) && scaffoldFaceAccess(from, target);
    }

    private ShelterWorkReservations.NativeOutcome placeClaimedScaffold(UUID workerId, UUID settlement,
            BlockPoint from, BlockPoint point, RealmScaffoldClaim.Installation claim, Retreat retreat) {
        var target = claim.position();
        if (!withinCleanupReach(from, point)
                || !permitted(from) || !clearedScaffoldPosition(point) || !permitted(retreat.refuge())
                || !(level.getEntityInAnyDimension(workerId) instanceof CitizenEntity worker)
                || worker.level() != level || !worker.isAlive() || !worker.belongsToProjection(settlement)
                || !MinecraftCitizenProjection.atFeet(worker, new Rest(from, 0).feet())
                || !usableWorkStand(worker, from, new MinecraftCitizenSpawnProbe(level))
                || !scaffoldFaceAccess(from, point)
                || !canRetreat(workerId, settlement, from, point, scaffoldRetreat(retreat))) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        var chunk = loaded(point);
        if (chunk == null || !level.getEntities((Entity) null, new AABB(target), entity -> !entity.isRemoved()).isEmpty()
                || !(BuiltInRegistries.BLOCK.getValue(RealmScaffolding.BLOCK_KEY.identifier()) instanceof RealmScaffolding scaffold)) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        var proposed = dryScaffoldPlacement(point, scaffold);
        if (proposed == null
                || !level.getEntities((Entity) null, new AABB(target), entity -> !entity.isRemoved()).isEmpty()) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        var state = proposed.setValue(RealmScaffolding.MANAGED, true);
        // No arbitrary callbacks after physical validation. From the first
        // write on, ambiguity is never treated as a retryable refusal.
        if (!level.setBlockAndUpdate(target, state) || chunk.getBlockState(target) != state
                || !(chunk.getBlockEntities().get(target) instanceof RealmScaffoldClaim placed)
                || !placed.bindNew(claim)) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        return RealmScaffoldClaim.observed(level, target).filter(claim::equals).isPresent()
                ? ShelterWorkReservations.NativeOutcome.APPLIED : ShelterWorkReservations.NativeOutcome.UNCERTAIN;
    }

    /** Preview the exact planned support, without touching construction stock. */
    boolean canInstallScaffold(ShelterBuildSite.SupportAction action, UUID worker, UUID settlement, Retreat retreat) {
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return false;
        }
        var from = action.stance();
        var point = action.point();
        var target = position(point);
        var chunk = permitted(point) ? loaded(point) : null;
        return chunk != null && chunk.getBlockState(target).isAir()
                && level.getEntities((Entity) null, new AABB(target), entity -> !entity.isRemoved()).isEmpty()
                && BuiltInRegistries.BLOCK.getValue(RealmScaffolding.BLOCK_KEY.identifier()) instanceof RealmScaffolding scaffold
                && permitted(from) && scaffoldFaceAccess(from, point)
                && canRetreat(worker, settlement, from, point, scaffoldRetreat(retreat))
                && dryScaffoldPlacement(point, scaffold) != null;
    }

    private static Retreat scaffoldRetreat(Retreat retreat) {
        // The work schedule already spans the construction site. Use the same
        // bounded work window here, not the smaller ordinary walk radius.
        return retreat.construction() ? retreat : new Retreat(retreat.refuge(), retreat.occupied(), retreat.budget(), true, retreat.witness());
    }

    boolean matchesAnchoredInstallations(List<RealmScaffoldClaim.Installation> claims) {
        return matchesInstallations(claims, false);
    }

    /** At the verified refuge, an already removed support is no longer needed. */
    boolean matchesCompletionScaffolds(List<RealmScaffoldClaim.Installation> claims) {
        return matchesInstallations(claims, true);
    }

    private boolean matchesInstallations(List<RealmScaffoldClaim.Installation> claims, boolean allowCleared) {
        if (claims.isEmpty()) return true;
        var support = new MinecraftScaffoldSupport(this::loadedScaffoldState);
        for (var claim : claims) {
            var pos = claim.position();
            var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
            var chunk = permitted(point) ? loaded(point) : null;
            if (chunk == null) return false;
            var state = chunk.getBlockState(pos);
            if (allowCleared && clearedScaffoldCell(state,
                    () -> chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) != null)) continue;
            if (!support.confirmed(pos.getX(), pos.getY(), pos.getZ(), state)
                    || RealmScaffoldClaim.observed(level, pos).filter(claim::equals).isEmpty()) return false;
        }
        return true;
    }

    /** Conservative first cleanup path: one dry support, outside the house, reachable from the refuge. */
    boolean canRemoveIsolatedScaffold(RealmScaffoldClaim.Installation claim, Cuboid house, BlockPoint refuge,
            UUID workerId, UUID settlement) {
        var target = claim.position();
        var point = new BlockPoint(target.getX(), target.getY(), target.getZ());
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread() || player.level() != level
                || player.isSpectator() || !player.mayBuild() || house.contains(point)
                || (refuge.x() == point.x() && refuge.z() == point.z())
                || !withinCleanupReach(refuge, point)
                || !matchesAnchoredInstallations(List.of(claim))
                || !(level.getEntityInAnyDimension(workerId) instanceof CitizenEntity worker)
                || worker.level() != level || !worker.isAlive() || !worker.belongsToProjection(settlement)
                || !MinecraftCitizenProjection.atFeet(worker, new Rest(refuge, 0).feet())
                || !usableWorkStand(worker, refuge, new MinecraftCitizenSpawnProbe(level))
                || !scaffoldFaceAccess(refuge, point, true)) return false;
        // A deck or attachable neighbouring block may depend on this section.
        // Air and inert full terrain on the sides cannot be supported by it.
        for (var side : Direction.values()) {
            if (side == Direction.DOWN) continue; // Anchored support already checked.
            var neighbour = target.relative(side);
            var p = new BlockPoint(neighbour.getX(), neighbour.getY(), neighbour.getZ());
            if (!clearedScaffoldPosition(p) && (side == Direction.UP || !inertCleanupNeighbour(p))) return false;
        }
        var danger = new AABB(target).expandTowards(0, 1, 0);
        return level.getEntities((Entity) null, danger, entity -> !entity.isRemoved()).isEmpty();
    }

    private boolean inertCleanupNeighbour(BlockPoint point) {
        var chunk = permitted(point) ? loaded(point) : null;
        if (chunk == null) return false;
        var pos = position(point);
        var state = chunk.getBlockState(pos);
        var block = state.getBlock();
        return BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft")
                && state == block.defaultBlockState() && !block.hasDynamicShape()
                && !(block instanceof net.minecraft.world.level.block.FallingBlock)
                && !state.hasBlockEntity() && !state.isSignalSource() && !state.isRandomlyTicking()
                && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, pos);
    }

    static boolean withinCleanupReach(BlockPoint from, BlockPoint target) {
        return StarterBuildStall.RepairApproach.reach(from, target);
    }

    /** Apply exactly the pending owner-selected native effect, with no drops or stock debit. */
    ShelterWorkReservations.NativeOutcome removeIsolatedScaffold(MinecraftStarterApproval.PendingCleanup pending,
            Cuboid house, BlockPoint refuge, UUID worker, UUID settlement) {
        var claim = pending.claim();
        if (!canRemoveIsolatedScaffold(claim, house, refuge, worker, settlement)) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        if (!level.setBlockAndUpdate(claim.position(), Blocks.AIR.defaultBlockState())) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        return clearedScaffoldPosition(pending.target()) ? ShelterWorkReservations.NativeOutcome.APPLIED
                : ShelterWorkReservations.NativeOutcome.UNCERTAIN;
    }

    /** An absent owned support must be observed in loaded, locally permitted terrain. */
    boolean clearedScaffoldPosition(BlockPoint point) {
        var chunk = permitted(point) ? loaded(point) : null;
        if (chunk == null) return false;
        var pos = position(point);
        return clearedScaffoldCell(chunk.getBlockState(pos),
                () -> chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) != null);
    }

    static boolean clearedScaffoldCell(BlockState state, java.util.function.BooleanSupplier hasBlockEntity) {
        return (state.is(Blocks.AIR) || state.is(Blocks.CAVE_AIR)) && !hasBlockEntity.getAsBoolean();
    }

    private BlockState loadedScaffoldState(BlockPos pos) {
        var next = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        var available = permitted(next) ? loaded(next) : null;
        return available == null ? null : available.getBlockState(pos);
    }

    private BlockState dryScaffoldPlacement(BlockPoint point, RealmScaffolding scaffold) {
        return new MinecraftScaffoldSupport(this::loadedScaffoldState).dryPlacement(
                point.x(), point.y(), point.z(), scaffold);
    }

    private static boolean matchesOrdinaryItem(ItemStack stack, NamespacedId item, int count) {
        if (count == 0) return stack.isEmpty();
        if (stack.isEmpty() || stack.getCount() != count || count > stack.getMaxStackSize()
                || !stack.getComponentsPatch().isEmpty()) return false;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key != null && BuiltInRegistries.ITEM.getValue(key) == stack.getItem()
                && item.equals(new NamespacedId(key.getNamespace(), key.getPath()));
    }

    /** Face access within the bounded Manhattan reach, without loading terrain. */
    private boolean scaffoldFaceAccess(BlockPoint from, BlockPoint target) {
        return scaffoldFaceAccess(from, target, false);
    }

    private boolean scaffoldFaceAccess(BlockPoint from, BlockPoint target, boolean occupiedTarget) {
        var chunk = permitted(from) ? loaded(from) : null;
        if (chunk == null) return false;
        if (occupiedTarget && from.equals(target)) return true;
        if (!MinecraftCitizenSpawnProbe.isClear(chunk.getBlockState(position(from)).getBlock())) return false;
        if (from.equals(target)) return true;
        int x = Integer.compare(target.x(), from.x());
        int y = Integer.compare(target.y(), from.y());
        int z = Integer.compare(target.z(), from.z());
        return (x != 0 && scaffoldFaceAccess(new BlockPoint(from.x() + x, from.y(), from.z()), target, occupiedTarget))
                || (y != 0 && scaffoldFaceAccess(new BlockPoint(from.x(), from.y() + y, from.z()), target, occupiedTarget))
                || (z != 0 && scaffoldFaceAccess(new BlockPoint(from.x(), from.y(), from.z() + z), target, occupiedTarget));
    }

    enum TargetClearance { CLEAR, MATCHES, REFUSED, CANDIDATE, CLEARED, UNCERTAIN }

    /** Check the approved next cell without reading or taking custody of its inventory. */
    boolean blockingStorage(ShelterConstructionOrder.Step step) {
        var at = step.cell().point();
        var desired = step.cell().block().toOptional().orElse(null);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread() || player.level() != level
                || player.isSpectator() || !player.mayBuild() || desired == null || !approved.test(step)
                || !permitted(at)) return false;
        var chunk = loaded(at);
        return chunk != null && isBlockingStorage(chunk.getBlockState(position(at)), desired);
    }

    static boolean isBlockingStorage(BlockState state, NamespacedId wanted) {
        if (!MinecraftStorageDiscovery.isStorage(state.getBlock())) return false;
        var observed = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return !wanted.namespace().equals(observed.getNamespace()) || !wanted.path().equals(observed.getPath());
    }

    /** Only the exact next permanent target, never nearby terrain or a matching block. */
    TargetClearance clearWrongTarget(ShelterConstructionOrder.Step step, BlockPoint standing, Retreat retreat) {
        var target = step.cell().point();
        var desired = step.cell().block().toOptional().orElse(null);
        if (!ExperimentalFeatures.enabled() || !level.getServer().isSameThread() || player.level() != level
                || player.isSpectator() || !player.mayBuild() || desired == null || !approved.test(step)
                || !permitted(target)) return TargetClearance.REFUSED;
        var chunk = loaded(target);
        if (chunk == null) return TargetClearance.REFUSED;
        var at = position(target);
        var original = chunk.getBlockState(at);
        var classification = classifyClearance(original, desired);
        if (classification != TargetClearance.CANDIDATE) return classification;
        if (!(level.getEntityInAnyDimension(step.worker()) instanceof CitizenEntity worker)
                || worker.level() != level || !worker.isAlive() || !worker.belongsToProjection(step.settlement())
                || !worker.blockPosition().equals(position(standing))
                || !usableWorkStand(worker, standing, new MinecraftCitizenSpawnProbe(level))
                || Math.abs((long) standing.x() - target.x()) + Math.abs((long) standing.y() - target.y())
                        + Math.abs((long) standing.z() - target.z()) > ShelterConstructionOrder.MAX_REACH
                || !MinecraftVanillaHomeSight.visible(standing, target, worker.getEyeHeight(), level.getMinY(),
                        level.getHeight(), pos -> {
                            if (pos.equals(at)) return Blocks.AIR.defaultBlockState();
                            var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
                            return MinecraftShelterBuildSnapshot.loadedState(level, player, territory::contains, pos, point);
                        })
                || !pathKeepsFooting(target, retreat.witness())
                || !canRetreat(step.worker(), step.settlement(), standing, target, retreat)) return TargetClearance.REFUSED;
        // Don't break an occupied block, its supporting surface, a container, or
        // a block adjacent to fluid, a dependent attachment or a special block.
        var body = new AABB(at.getX(), at.getY(), at.getZ(), at.getX() + 1.0, at.getY() + 3.0, at.getZ() + 1.0);
        if (!level.getEntities((Entity) null, body, entity -> !entity.isRemoved()).isEmpty()
                || !original.isCollisionShapeFullBlock(level, at) || original.getDestroySpeed(level, at) < 0
                || chunk.getBlockEntities().containsKey(at) || !passiveNeighbors(at)) return TargetClearance.REFUSED;
        if (loaded(target) != chunk || chunk.getBlockState(at) != original) return TargetClearance.REFUSED;
        // Native drops are preserved. Clearance is a separate action and never debits stock.
        return level.destroyBlock(at, true, worker, Block.UPDATE_LIMIT)
                && loaded(target) == chunk && chunk.getBlockState(at).isAir()
                ? TargetClearance.CLEARED : TargetClearance.UNCERTAIN;
    }

    static TargetClearance classifyClearance(BlockState state, NamespacedId desired) {
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (desired.namespace().equals(id.getNamespace()) && desired.path().equals(id.getPath())) {
            return TargetClearance.MATCHES;
        }
        if (state.isAir()) return TargetClearance.CLEAR;
        return passiveClearanceBlock(state) && state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0
                ? TargetClearance.CANDIDATE : TargetClearance.REFUSED;
    }

    private static boolean passiveClearanceBlock(BlockState state) {
        return "minecraft".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())
                && state.getBlock().getClass() == Block.class && state.getProperties().isEmpty()
                && !state.hasBlockEntity() && state.getFluidState().isEmpty();
    }

    private boolean passiveNeighbors(BlockPos at) {
        for (var direction : Direction.values()) {
            var adjacent = at.relative(direction);
            var point = new BlockPoint(adjacent.getX(), adjacent.getY(), adjacent.getZ());
            if (!permitted(point)) return false;
            var chunk = loaded(point);
            if (chunk == null) return false;
            var state = chunk.getBlockState(adjacent);
            if (!state.isAir() && (!passiveClearanceBlock(state) || !state.isCollisionShapeFullBlock(level, adjacent)
                    || chunk.getBlockEntities().containsKey(adjacent))) return false;
        }
        return true;
    }

    static boolean pathKeepsFooting(BlockPoint target, List<BlockPoint> witness) {
        return !witness.isEmpty() && witness.stream().noneMatch(feet -> feet.x() == target.x()
                && feet.z() == target.z() && (long) feet.y() - target.y() == 1);
    }

    /**
     * Experimental native callback for a journal-bound placement. The host
     * must exclude competing physical mutations and provide a platform-specific
     * protection check; no caller may infer that mayInteract covers mod claims.
     * Only pre-write refusals are NO_EFFECT. After a write attempt, any
     * unexpected state is UNCERTAIN, never an automatic retry or rollback.
     * Neighbor notifications are native side effects and are not transactional.
     */
    ShelterWorkReservations.NativeOutcome apply(ShelterPlacementIntent intent,
            ShelterWorkReservations.PendingStep pending, BlockPoint standing,
            Retreat retreat, Predicate<ShelterPlacementIntent> protectionAdmission) {
        requireNonNull(retreat);
        requireNonNull(protectionAdmission);
        if (!level.getServer().isSameThread() || !protectionAdmission.test(intent)
                || revalidate(intent, pending, standing).isErr()) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        var target = position(intent.target());
        var desiredId = Identifier.fromNamespaceAndPath(intent.desiredBlock().namespace(), intent.desiredBlock().path());
        var desired = BuiltInRegistries.BLOCK.getValue(desiredId);
        if (desired == null || !desiredId.equals(BuiltInRegistries.BLOCK.getKey(desired))
                || !desired.defaultBlockState().getProperties().isEmpty()
                || desired.defaultBlockState().hasBlockEntity()) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        // Conservative full-cell occupancy, including non-collidable entities.
        if (!level.getEntities((Entity) null, new AABB(target), entity -> !entity.isRemoved()).isEmpty()) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        if (intent.classify(observe(intent)) != ShelterPlacementIntent.Recovery.UNCHANGED) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        // Treat the new block as solid without writing it. A blocked or unknown
        // retreat defers placement without consuming an item or touching the site.
        if (!canRetreat(intent.worker(), intent.settlement(), standing, intent.target(), retreat)) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        // Do not call arbitrary admission callbacks between final occupancy
        // validation and the first write. Both chunks must still be loaded.
        if (loaded(intent.target()) == null || loaded(intent.source()) == null
                || !level.getEntities((Entity) null, new AABB(target), entity -> !entity.isRemoved()).isEmpty()) {
            return ShelterWorkReservations.NativeOutcome.NO_EFFECT;
        }
        if (!level.setBlockAndUpdate(target, desired.defaultBlockState())) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        // Notifications may have changed the source or the new block. Never
        // debit another slot, and never undo a block on ambiguous evidence.
        if (intent.classify(observe(intent)) != ShelterPlacementIntent.Recovery.BLOCK_ONLY) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        var sourceChunk = loaded(intent.source());
        if (sourceChunk == null) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        var barrel = ordinaryBarrel(sourceChunk, position(intent.source()), level);
        if (barrel == null) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        var removed = barrel.removeItem(intent.slot(), intent.cost());
        barrel.setChanged();
        var removedId = BuiltInRegistries.ITEM.getKey(removed.getItem());
        if (removed.isEmpty() || removed.getCount() != intent.cost()
                || !removed.getComponentsPatch().isEmpty() || removedId == null
                || BuiltInRegistries.ITEM.getValue(removedId) != removed.getItem()
                || !intent.item().equals(new NamespacedId(removedId.getNamespace(), removedId.getPath()))) {
            return ShelterWorkReservations.NativeOutcome.UNCERTAIN;
        }
        return intent.classify(observe(intent)) == ShelterPlacementIntent.Recovery.APPLIED
                ? ShelterWorkReservations.NativeOutcome.APPLIED : ShelterWorkReservations.NativeOutcome.UNCERTAIN;
    }

    /**
     * Read the exact recorded target and barrel slot, including an exhausted
     * stack. This does not require the worker to still be present, but does
     * require current owner interaction and stock-source authority.
     * An absent result cannot justify clearing or replaying a journal.
     * A returned observation cannot establish who caused the effects.
     */
    Option<ShelterPlacementIntent.Observation> observe(ShelterPlacementIntent intent) {
        requireNonNull(intent);
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator()
                || !player.mayBuild() || !intent.dimension().equals(MinecraftRealmZones.dimension(level))
                || intent.slot() >= BARREL_SLOTS || !permitted(intent.target()) || !permitted(intent.source())
                || !extractionAuthorized.test(intent.source())) {
            return none();
        }
        var targetChunk = loaded(intent.target());
        var sourceChunk = loaded(intent.source());
        if (targetChunk == null || sourceChunk == null) {
            return none();
        }
        var state = targetChunk.getBlockState(position(intent.target()));
        // The journal only represents exact stateless blocks, not block entities or properties.
        if (!state.getProperties().isEmpty() || state.hasBlockEntity()) {
            return none();
        }
        var targetId = blockIdentity(state);
        if (targetId.isNone()) {
            return none();
        }
        var barrel = ordinaryBarrel(sourceChunk, position(intent.source()), level);
        if (barrel == null) {
            return none();
        }
        var stack = barrel.getItem(intent.slot());
        var block = targetId.toOptional().orElseThrow();
        if (stack.isEmpty()) {
            return some(new ShelterPlacementIntent.Observation(block, intent.item(), 0));
        }
        if (!stack.getComponentsPatch().isEmpty()) {
            return none();
        }
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (item == null || BuiltInRegistries.ITEM.getValue(item) != stack.getItem()) {
            return none();
        }
        return some(new ShelterPlacementIntent.Observation(block,
                new NamespacedId(item.getNamespace(), item.getPath()), stack.getCount()));
    }

    /**
     * Loaded-only verification of the archived prefix. No original worker
     * or stock source is needed for this read, and no clearance is created.
     */
    ShelterPlacementJournal.PrefixObservation inspectPrefixCell(NamespacedId dimension,
            MaterializedShelter.Cell expected) {
        requireNonNull(dimension);
        requireNonNull(expected);
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator()
                || !player.mayBuild() || !dimension.equals(MinecraftRealmZones.dimension(level))
                || !permitted(expected.point())) {
            return ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
        }
        var chunk = loaded(expected.point());
        if (chunk == null) {
            return ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
        }
        var state = chunk.getBlockState(position(expected.point()));
        if (!state.getProperties().isEmpty() || state.hasBlockEntity()) {
            return ShelterPlacementJournal.PrefixObservation.CONFLICT;
        }
        boolean matches = expected.block().isNone()
                ? MinecraftCitizenSpawnProbe.isClear(state.getBlock())
                : blockIdentity(state).isSomeAnd(expected.block().toOptional().orElseThrow()::equals);
        return matches ? ShelterPlacementJournal.PrefixObservation.MATCH
                : ShelterPlacementJournal.PrefixObservation.CONFLICT;
    }

    private static Option<NamespacedId> blockIdentity(BlockState state) {
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (key == null || BuiltInRegistries.BLOCK.getValue(key) != state.getBlock()) {
            return none();
        }
        return some(new NamespacedId(key.getNamespace(), key.getPath()));
    }

    // Only the already-loaded, ordinary vanilla barrel; no loot unpacking.
    static BarrelBlockEntity ordinaryBarrel(LevelChunk chunk, BlockPos pos, ServerLevel level) {
        if (chunk.getBlockState(pos).getBlock() != Blocks.BARREL) {
            return null;
        }
        // A regular lookup can promote pending NBT or create a missing entity.
        // Observe only the already materialized vanilla container.
        var container = chunk.getBlockEntities().get(pos);
        if (!(container instanceof BarrelBlockEntity barrel) || barrel.getClass() != BarrelBlockEntity.class
                || barrel.isRemoved() || barrel.getLevel() != level || barrel.isLocked()
                || barrel.getLootTable() != null || barrel.getContainerSize() != BARREL_SLOTS) {
            return null;
        }
        return barrel;
    }

    private Result<ShelterPlacementIntent, Failure> prepareSlots(ShelterWorkReservations.PendingStep pending,
            BlockPoint standing, BlockPoint source, int firstSlot, int endSlot) {
        requireNonNull(pending);
        requireNonNull(standing);
        requireNonNull(source);
        var step = pending.step();
        var target = step.cell().point();
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator()
                || !player.mayBuild() || !approved.test(step) || !extractionAuthorized.test(source)
                || !permitted(standing) || !permitted(target) || !permitted(source)) return err(Failure.DENIED);
        var targetChunk = loaded(target);
        var sourceChunk = loaded(source);
        if (targetChunk == null || sourceChunk == null || loaded(standing) == null) return err(Failure.UNAVAILABLE);
        var entity = level.getEntityInAnyDimension(step.worker());
        long distance = Math.abs((long) standing.x() - target.x()) + Math.abs((long) standing.y() - target.y())
                + Math.abs((long) standing.z() - target.z());
        if (!(entity instanceof CitizenEntity citizen) || !citizen.belongsToProjection(step.settlement())
                || citizen.level() != level || !citizen.isAlive() || !citizen.blockPosition().equals(position(standing))
                || distance > ShelterConstructionOrder.MAX_REACH) return err(Failure.WORKER);
        if (target.equals(source) || target.equals(standing)
                || (target.x() == standing.x() && target.z() == standing.z()
                && (long) target.y() == (long) standing.y() + 1)) return err(Failure.TARGET);
        // A route may have ended before support, clearance or occupancy
        // changed. Recheck the live stand before authorizing any write.
        if (!usableWorkStand(citizen, standing, new MinecraftCitizenSpawnProbe(level))) {
            return err(Failure.WORKER);
        }
        var state = targetChunk.getBlockState(position(target));
        if (!MinecraftCitizenSpawnProbe.isClear(state.getBlock()) || !state.getProperties().isEmpty()) {
            return err(Failure.TARGET);
        }
        // Clearance verification has no material intent and is handled separately.
        if (step.cell().block().isNone() || pending.cost().isNone()) return err(Failure.COST);
        var block = step.cell().block().toOptional().orElseThrow();
        var cost = pending.cost().toOptional().orElseThrow();
        if (!MinecraftPlacementMaterials.resolve(new SampleBlockState(block, Map.of())).isSomeAnd(cost::equals)) {
            return err(Failure.COST);
        }
        var sourcePos = position(source);
        var barrel = ordinaryBarrel(sourceChunk, sourcePos, level);
        if (barrel == null) return err(Failure.SOURCE);
        for (int slot = firstSlot; slot < endSlot; slot++) {
            var stack = barrel.getItem(slot);
            if (stack.isEmpty() || !stack.getComponentsPatch().isEmpty() || stack.getCount() < cost.itemsPerCell()) continue;
            var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null || BuiltInRegistries.ITEM.getValue(id) != stack.getItem()
                    || !cost.item().equals(new NamespacedId(id.getNamespace(), id.getPath()))) continue;
            var old = blockIdentity(state);
            if (old.isNone()) return err(Failure.TARGET);
            return ok(new ShelterPlacementIntent(step.order(), step.settlement(), step.worker(), step.approval(),
                    step.index(), MinecraftRealmZones.dimension(level), target,
                    old.toOptional().orElseThrow(), block, source, slot, cost.item(),
                    stack.getCount(), cost.itemsPerCell()));
        }
        return err(Failure.STOCK);
    }
}
