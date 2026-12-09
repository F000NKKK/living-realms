package io.github.f000nkkk.livingrealms.core.settlement;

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
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-confined founding and territory lookup, backed by the existing LRMS spatial index. */
public final class SettlementRegistry implements AutoCloseable {

    public static final int INITIAL_RADIUS = 16;
    private static final NamespacedId TERRITORY = new NamespacedId("livingrealms", "settlement_territory");
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(TERRITORY, new ZoneType(TERRITORY, true));

    public record Settlement(UUID id, UUID founder, NamespacedId dimension, Cuboid territory, Revision revision) {}

    private final Map<NamespacedId, Cuboid> dimensions;
    private final SpatialZoneRegistry territories;

    private SettlementRegistry(Map<NamespacedId, Cuboid> dimensions, SpatialZoneRegistry territories) {
        this.dimensions = dimensions;
        this.territories = territories;
    }

    /** Settlement territories have a separate semantic index from editable planning zones. */
    public static Result<SettlementRegistry, ZoneMutationError> create(Map<NamespacedId, Cuboid> dimensions,
            int capacity, MemoryBudget budget) {
        var worlds = Map.copyOf(dimensions);
        return SpatialZoneRegistry.create(worlds, TYPES, capacity, Long.MAX_VALUE, budget)
                .map(registry -> new SettlementRegistry(worlds, registry));
    }

    /**
     * Restore only founding territories from an independent authoritative archive.
     * Validate domain shape before allocating the existing LRMS spatial index.
     */
    public static Result<SettlementRegistry, ZoneMutationError> restore(ZoneArchive archive,
            Map<NamespacedId, Cuboid> dimensions, int capacity, MemoryBudget budget) {
        requireNonNull(archive);
        requireNonNull(budget);
        var worlds = Map.copyOf(dimensions);
        if (archive.zones().size() > capacity) {
            return err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        for (var zone : archive.zones()) {
            var definition = zone.definition();
            if (!TERRITORY.equals(definition.type())) {
                return err(ZoneMutationError.UNKNOWN_TYPE);
            }
            var world = worlds.get(definition.dimension());
            if (world == null) {
                return err(ZoneMutationError.UNKNOWN_DIMENSION);
            }
            var bounds = definition.bounds();
            if ((long) bounds.max().x() - bounds.min().x() != 2L * INITIAL_RADIUS
                    || (long) bounds.max().z() - bounds.min().z() != 2L * INITIAL_RADIUS
                    || bounds.min().y() != world.min().y() || bounds.max().y() != world.max().y()) {
                return err(ZoneMutationError.OUT_OF_BOUNDS);
            }
            if (!Revision.INITIAL.equals(zone.contentRevision())) {
                return err(ZoneMutationError.INVALID_REVISION);
            }
        }
        return SpatialZoneRegistry.restore(archive, worlds, TYPES, capacity, Long.MAX_VALUE, budget)
                .map(registry -> new SettlementRegistry(worlds, registry));
    }

    public Revision revision() {
        return territories.revision();
    }

    public int count() {
        return territories.zoneCount();
    }

    /** Immutable metadata only; the spatial index is reconstructed on restore. */
    public ZoneArchive archive() {
        return territories.archive();
    }

    /**
     * Trusted server supplies the founding actor, fresh identity and actual
     * anchor. A fixed initial horizontal footprint spans the dimension height;
     * no manual cuboid or inventory permission is created.
     */
    public Result<Settlement, ZoneMutationError> found(UUID id, UUID founder, NamespacedId dimension,
            BlockPoint anchor) {
        territories.revision(); // Check owner and lifetime before any early rejection.
        requireNonNull(id);
        requireNonNull(founder);
        requireNonNull(dimension);
        requireNonNull(anchor);
        var world = dimensions.get(dimension);
        if (world == null) {
            return err(ZoneMutationError.UNKNOWN_DIMENSION);
        }
        if (!world.contains(anchor)) {
            return err(ZoneMutationError.OUT_OF_BOUNDS);
        }
        long minX = (long) anchor.x() - INITIAL_RADIUS;
        long maxX = (long) anchor.x() + INITIAL_RADIUS;
        long minZ = (long) anchor.z() - INITIAL_RADIUS;
        long maxZ = (long) anchor.z() + INITIAL_RADIUS;
        if (minX < world.min().x() || maxX > world.max().x()
                || minZ < world.min().z() || maxZ > world.max().z()) {
            return err(ZoneMutationError.OUT_OF_BOUNDS);
        }
        var bounds = new Cuboid(new BlockPoint((int) minX, world.min().y(), (int) minZ),
                new BlockPoint((int) maxX, world.max().y(), (int) maxZ));
        return territories.create(founder, id, new ZoneDefinition(dimension, TERRITORY, bounds))
                .map(SettlementRegistry::settlement);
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
    }
}
