package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchive;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-confined founding and territory lookup, backed by the existing LRMS spatial index. */
public final class SettlementRegistry implements AutoCloseable {

    /** Four chunks on each side of the marker's chunk, inclusively. */
    public static final int INITIAL_CHUNK_RADIUS = 4;
    private static final int BLOCKS_PER_CHUNK = 16;
    static final int EXISTING_CENTERED_RADIUS = 16;
    // Logical policy allowance for both metadata maps, anchor and bounded display strings.
    private static final long METADATA_BYTES_PER_SETTLEMENT = 512;
    private static final NamespacedId TERRITORY = new NamespacedId("livingrealms", "settlement_territory");
    private static final NamespacedId CAPITAL = new NamespacedId("livingrealms", "capital_territory");
    private static final NamespacedId DEPENDENT = new NamespacedId("livingrealms", "dependent_territory");
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(
            TERRITORY, new ZoneType(TERRITORY, true),
            CAPITAL, new ZoneType(TERRITORY, true),
            DEPENDENT, new ZoneType(TERRITORY, true));

    public record Settlement(UUID id, UUID founder, NamespacedId dimension, Cuboid territory, Revision revision) {}

    private final Map<NamespacedId, Cuboid> dimensions;
    private final SpatialZoneRegistry territories;
    // Bounded cold reference metadata, one immutable point per admitted territory.
    private Map<UUID, BlockPoint> anchors;
    private Map<UUID, SettlementNames> names;
    private final MemoryReservation metadataReservation;

    private SettlementRegistry(Map<NamespacedId, Cuboid> dimensions, SpatialZoneRegistry territories,
            Map<UUID, BlockPoint> anchors, Map<UUID, SettlementNames> names, MemoryReservation metadataReservation) {
        this.dimensions = dimensions;
        this.territories = territories;
        this.anchors = anchors;
        this.names = names;
        this.metadataReservation = metadataReservation;
    }

    /** Maximum admitted logical bytes for spatial index and live founding/name metadata. */
    public static long memoryBytes(int capacity) {
        return SpatialZoneRegistry.indexMemoryBytes(capacity) + METADATA_BYTES_PER_SETTLEMENT * capacity;
    }

    /** Settlement territories have a separate semantic index from editable planning zones. */
    public static Result<SettlementRegistry, ZoneMutationError> create(Map<NamespacedId, Cuboid> dimensions,
            int capacity, MemoryBudget budget) {
        var worlds = Map.copyOf(dimensions);
        return SpatialZoneRegistry.create(worlds, TYPES, capacity, Long.MAX_VALUE, budget)
                .andThen(registry -> admitMetadata(worlds, registry, new HashMap<>(), new HashMap<>(), capacity, budget));
    }

    /**
     * Restore only founding territories from an independent authoritative archive.
     * Validate domain shape before allocating the existing LRMS spatial index.
     */
    public static Result<SettlementRegistry, ZoneMutationError> restore(SettlementArchive archive,
            Map<NamespacedId, Cuboid> dimensions, int capacity, MemoryBudget budget) {
        requireNonNull(archive);
        requireNonNull(budget);
        var worlds = Map.copyOf(dimensions);
        if (archive.entries().size() > capacity) {
            return err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        // Cold, capacity-bounded reference sets; no retained second index.
        var capitalFounders = new HashSet<UUID>();
        var dependentFounders = new HashSet<UUID>();
        var anchors = new HashMap<UUID, BlockPoint>();
        var names = new HashMap<UUID, SettlementNames>();
        for (var entry : archive.entries()) {
            var zone = entry.zone();
            var definition = zone.definition();
            if (!TYPES.containsKey(definition.type())) {
                return err(ZoneMutationError.UNKNOWN_TYPE);
            }
            var world = worlds.get(definition.dimension());
            if (world == null) {
                return err(ZoneMutationError.UNKNOWN_DIMENSION);
            }
            var bounds = definition.bounds();
            var anchor = entry.anchor();
            if (!world.contains(anchor) || !bounds.contains(anchor)
                    || bounds.min().y() != world.min().y() || bounds.max().y() != world.max().y()
                    || (!matchesChunkFootprint(bounds, anchor) && !matchesExistingFootprint(bounds, anchor))) {
                return err(ZoneMutationError.OUT_OF_BOUNDS);
            }
            if (anchors.putIfAbsent(zone.id(), anchor) != null) {
                return err(ZoneMutationError.DUPLICATE_ID);
            }
            var display = entry.names();
            if (!display.validStored() || (!display.polity().isEmpty() && !CAPITAL.equals(definition.type()))
                    || (!display.equals(SettlementNames.EMPTY) && TERRITORY.equals(definition.type()))) {
                return err(ZoneMutationError.FORBIDDEN);
            }
            if (Revision.INITIAL.equals(zone.contentRevision()) != display.equals(SettlementNames.EMPTY)) {
                return err(ZoneMutationError.INVALID_REVISION);
            }
            if (!display.equals(SettlementNames.EMPTY)) {
                names.put(zone.id(), display);
            }
            if (CAPITAL.equals(definition.type()) && !capitalFounders.add(zone.owner())) {
                return err(ZoneMutationError.FORBIDDEN);
            }
            if (DEPENDENT.equals(definition.type())) {
                dependentFounders.add(zone.owner());
            }
        }
        if (!capitalFounders.containsAll(dependentFounders)) {
            return err(ZoneMutationError.NOT_FOUND);
        }
        var zones = new ZoneArchive(archive.revision(), archive.entries().stream()
                .map(SettlementArchive.Entry::zone).toList());
        return SpatialZoneRegistry.restore(zones, worlds, TYPES, capacity, Long.MAX_VALUE, budget)
                .andThen(registry -> admitMetadata(worlds, registry, anchors, names, capacity, budget));
    }

    /** Transfer both reservations to the published registry, or close the staged spatial index on refusal. */
    private static Result<SettlementRegistry, ZoneMutationError> admitMetadata(Map<NamespacedId, Cuboid> worlds,
            SpatialZoneRegistry registry, Map<UUID, BlockPoint> anchors, Map<UUID, SettlementNames> names,
            int capacity, MemoryBudget budget) {
        var admitted = budget.reserve(METADATA_BYTES_PER_SETTLEMENT * capacity)
                .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED);
        if (admitted.isErr()) {
            registry.close();
        }
        return admitted.map(reservation -> new SettlementRegistry(worlds, registry, anchors, names, reservation));
    }

    public Revision revision() {
        return territories.revision();
    }

    public int count() {
        return territories.zoneCount();
    }

    /** Immutable metadata only; the spatial index is reconstructed on restore. */
    public SettlementArchive archive() {
        var archive = territories.archive();
        return new SettlementArchive(archive.revision(), archive.zones().stream()
                .map(zone -> new SettlementArchive.Entry(zone, anchors.get(zone.id()), names.getOrDefault(zone.id(), SettlementNames.EMPTY))).toList());
    }

    /** Exact founding position, not a territory membership query. */
    public Option<Settlement> markerAt(NamespacedId dimension, BlockPoint point) {
        return at(dimension, point).filter(value -> point.equals(anchors.get(value.id()))
                && polityOf(value.id()).isSome());
    }

    public enum MarkerRemoval { UNREGISTERED, OWNER, DENIED }

    /** Registered markers may be mined only by their authenticated founder. No actor means environmental removal. */
    public MarkerRemoval markerRemoval(NamespacedId dimension, BlockPoint point, Option<UUID> actor) {
        requireNonNull(actor);
        return markerAt(dimension, point).match(marker -> actor.isSomeAnd(marker.founder()::equals)
                ? MarkerRemoval.OWNER : MarkerRemoval.DENIED, () -> MarkerRemoval.UNREGISTERED);
    }

    public record MarkerView(Settlement settlement, UUID polity) {}

    /** Read-only, exact-anchor view; no settlement metadata is returned to another actor. */
    public Option<MarkerView> inspectMarker(NamespacedId dimension, BlockPoint point, UUID actor, boolean capital) {
        requireNonNull(actor);
        return markerAt(dimension, point).filter(marker -> marker.founder().equals(actor))
                .andThen(marker -> polityOf(marker.id()).filter(polity -> polity.equals(marker.id()) == capital)
                        .map(polity -> new MarkerView(marker, polity)));
    }

    /** An existing anchor can only be restored by its founder with the original marker kind. */
    public boolean markerPlacementAllowed(NamespacedId dimension, BlockPoint point, UUID actor, boolean capital) {
        requireNonNull(actor);
        return markerAt(dimension, point).match(marker -> inspectMarker(dimension, point, actor, capital).isSome(),
                () -> true);
    }

    /**
     * Trusted server supplies the founding actor, fresh identity and actual
     * anchor. A fixed initial horizontal footprint spans the dimension height;
     * no manual cuboid or inventory permission is created.
     */
    public Result<Settlement, ZoneMutationError> found(UUID id, UUID founder, NamespacedId dimension,
            BlockPoint anchor) {
        return foundTerritory(id, founder, dimension, anchor, TERRITORY);
    }

    /**
     * First-slice policy: one capital per authenticated founder. Its stable
     * settlement UUID is also the polity ID. Diagnostic territories never
     * establish a polity. All terrain/protection checks belong to the caller.
     */
    public Result<Settlement, ZoneMutationError> foundCapital(UUID id, UUID founder, NamespacedId dimension,
            BlockPoint anchor) {
        territories.revision();
        requireNonNull(id);
        requireNonNull(founder);
        requireNonNull(dimension);
        requireNonNull(anchor);
        if (capitalOf(founder).isSome()) {
            return err(ZoneMutationError.FORBIDDEN);
        }
        return foundTerritory(id, founder, dimension, anchor, CAPITAL);
    }

    /** Explicit dependent founding; no new polity or implicit membership grant. */
    public Result<Settlement, ZoneMutationError> foundDependent(UUID id, UUID founder, NamespacedId dimension,
            BlockPoint anchor) {
        territories.revision();
        requireNonNull(id);
        requireNonNull(founder);
        requireNonNull(dimension);
        requireNonNull(anchor);
        if (capitalOf(founder).isNone()) {
            return err(ZoneMutationError.NOT_FOUND);
        }
        return foundTerritory(id, founder, dimension, anchor, DEPENDENT);
    }

    public record PolityMember(UUID id, NamespacedId dimension, BlockPoint anchor, String name) {}

    public enum NameTarget { SETTLEMENT, POLITY }

    public enum NameFailure { INVALID_NAME, FORBIDDEN, STALE_REVISION, REVISION_EXHAUSTED }

    /** Owner-only metadata edit; the state name belongs to its capital record. */
    public Result<SettlementNames, NameFailure> rename(UUID actor, UUID id, Revision expected, NameTarget target, String name) {
        requireNonNull(actor);
        requireNonNull(target);
        requireNonNull(expected);
        var found = territories.find(id);
        if (!SettlementNames.validName(name)) {
            return err(NameFailure.INVALID_NAME);
        }
        return found.filter(zone -> zone.owner().equals(actor) && !TERRITORY.equals(zone.definition().type())
                && (target != NameTarget.POLITY || CAPITAL.equals(zone.definition().type()))).match(zone -> {
            if (!zone.revision().equals(expected)) {
                return err(NameFailure.STALE_REVISION);
            }
            var old = names.getOrDefault(id, SettlementNames.EMPTY);
            var next = target == NameTarget.POLITY ? new SettlementNames(old.settlement(), name)
                    : new SettlementNames(name, old.polity());
            if (next.equals(old)) {
                return ok(old);
            }
            return territories.refresh(actor, id, expected).<NameFailure>mapErr(error -> NameFailure.REVISION_EXHAUSTED)
                    .map(updated -> {
                        names.put(id, next);
                        return next;
                    });
        }, () -> err(NameFailure.FORBIDDEN));
    }

    public Option<SettlementNames> namesFor(UUID actor, UUID id) {
        requireNonNull(actor);
        return territories.find(id).filter(zone -> zone.owner().equals(actor) && !TERRITORY.equals(zone.definition().type()))
                .map(zone -> names.getOrDefault(id, SettlementNames.EMPTY));
    }

    /** Owner-only detached roster; capital first, dependents in archive UUID order. */
    public List<PolityMember> polityMembers(UUID actor, UUID polity) {
        requireNonNull(actor);
        return territories.find(polity).filter(zone -> CAPITAL.equals(zone.definition().type())
                && actor.equals(zone.owner())).match(capital -> {
            var members = new ArrayList<PolityMember>();
            members.add(polityMember(capital));
            for (var zone : territories.archive().zones()) {
                if (DEPENDENT.equals(zone.definition().type()) && actor.equals(zone.owner())) {
                    members.add(polityMember(zone));
                }
            }
            return List.copyOf(members);
        }, List::of);
    }

    private PolityMember polityMember(SpatialZone zone) {
        return new PolityMember(zone.id(), zone.definition().dimension(), anchors.get(zone.id()),
                names.getOrDefault(zone.id(), SettlementNames.EMPTY).settlement());
    }

    /** Cold founder lookup; bounded by the existing territory registry capacity. */
    public Option<UUID> capitalOf(UUID founder) {
        requireNonNull(founder);
        for (var zone : territories.archive().zones()) {
            if (CAPITAL.equals(zone.definition().type()) && founder.equals(zone.owner())) {
                return some(zone.id());
            }
        }
        return none();
    }

    /** Diagnostic territories have no polity; dependent territory resolves to its capital. */
    public Option<UUID> polityOf(UUID settlementId) {
        return territories.find(settlementId).andThen(zone -> {
            if (CAPITAL.equals(zone.definition().type())) {
                return some(zone.id());
            }
            if (DEPENDENT.equals(zone.definition().type())) {
                return capitalOf(zone.owner());
            }
            return none();
        });
    }

    private Result<Settlement, ZoneMutationError> foundTerritory(UUID id, UUID founder, NamespacedId dimension,
            BlockPoint anchor, NamespacedId type) {
        territories.revision(); // Check owner and lifetime before any early rejection.
        requireNonNull(id);
        requireNonNull(founder);
        requireNonNull(dimension);
        requireNonNull(anchor);
        return foundingBounds(dimension, anchor).andThen(bounds ->
                territories.create(founder, id, new ZoneDefinition(dimension, type, bounds))
                        .map(zone -> {
                            anchors.put(zone.id(), anchor);
                            return settlement(zone);
                        }));
    }

    /** Read-only founding preview: same geometry as the authoritative create. */
    public Result<Cuboid, ZoneMutationError> previewFounding(UUID founder, NamespacedId dimension,
            BlockPoint anchor, boolean capital) {
        territories.revision();
        requireNonNull(founder);
        requireNonNull(dimension);
        requireNonNull(anchor);
        if (capital && capitalOf(founder).isSome()) {
            return err(ZoneMutationError.FORBIDDEN);
        }
        if (!capital && capitalOf(founder).isNone()) {
            return err(ZoneMutationError.NOT_FOUND);
        }
        return foundingBounds(dimension, anchor).andThen(bounds ->
                territories.intersecting(dimension, bounds).isEmpty()
                        ? ok(bounds) : err(ZoneMutationError.OVERLAP));
    }

    /** Candidate geometry within dimension bounds. Performs no permission or occupancy checks. */
    public Result<Cuboid, ZoneMutationError> foundingBounds(NamespacedId dimension, BlockPoint anchor) {
        territories.revision();
        requireNonNull(dimension);
        requireNonNull(anchor);
        var world = dimensions.get(dimension);
        if (world == null) {
            return err(ZoneMutationError.UNKNOWN_DIMENSION);
        }
        if (!world.contains(anchor)) {
            return err(ZoneMutationError.OUT_OF_BOUNDS);
        }
        long minX = chunkFirst(anchor.x());
        long minZ = chunkFirst(anchor.z());
        long maxX = chunkLast(minX);
        long maxZ = chunkLast(minZ);
        if (minX < world.min().x() || maxX > world.max().x()
                || minZ < world.min().z() || maxZ > world.max().z()) {
            return err(ZoneMutationError.OUT_OF_BOUNDS);
        }
        var bounds = new Cuboid(new BlockPoint((int) minX, world.min().y(), (int) minZ),
                new BlockPoint((int) maxX, world.max().y(), (int) maxZ));
        return ok(bounds);
    }

    private static long chunkFirst(int anchor) {
        return ((long) Math.floorDiv(anchor, BLOCKS_PER_CHUNK) - INITIAL_CHUNK_RADIUS) * BLOCKS_PER_CHUNK;
    }

    private static long chunkLast(long start) {
        return start + (2L * INITIAL_CHUNK_RADIUS + 1) * BLOCKS_PER_CHUNK - 1;
    }

    private static boolean matchesChunkFootprint(Cuboid bounds, BlockPoint anchor) {
        long minX = chunkFirst(anchor.x());
        long minZ = chunkFirst(anchor.z());
        return bounds.min().x() == minX && bounds.max().x() == chunkLast(minX)
                && bounds.min().z() == minZ && bounds.max().z() == chunkLast(minZ);
    }

    /** Saved areas are already authoritative. Do not silently enlarge them on load. */
    private static boolean matchesExistingFootprint(Cuboid bounds, BlockPoint anchor) {
        return bounds.min().x() == (long) anchor.x() - EXISTING_CENTERED_RADIUS
                && bounds.max().x() == (long) anchor.x() + EXISTING_CENTERED_RADIUS
                && bounds.min().z() == (long) anchor.z() - EXISTING_CENTERED_RADIUS
                && bounds.max().z() == (long) anchor.z() + EXISTING_CENTERED_RADIUS;
    }

    public Option<Settlement> find(UUID id) {
        return territories.find(id).map(SettlementRegistry::settlement);
    }

    /** Exclusive territory means at most one match; no ownership of world blocks is implied. */
    public Option<Settlement> at(NamespacedId dimension, BlockPoint point) {
        var matches = territories.intersecting(dimension, new Cuboid(point, point));
        return matches.isEmpty() ? none() : some(settlement(matches.getFirst()));
    }

    /** First slice admits only the founder as a member; no inferred guest or citizen membership. */
    public Option<UUID> founderMembershipAt(UUID actor, NamespacedId dimension, BlockPoint point) {
        requireNonNull(actor);
        return at(dimension, point).filter(value -> value.founder().equals(actor)).map(Settlement::id);
    }

    private static Settlement settlement(SpatialZone zone) {
        return new Settlement(zone.id(), zone.owner(), zone.definition().dimension(),
                zone.definition().bounds(), zone.revision());
    }

    @Override
    public void close() {
        territories.close();
        anchors = Map.of();
        names = Map.of();
        metadataReservation.close();
    }
}
