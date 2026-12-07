package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/**
 * Bounded, owner-confined cold metadata registry. Reads are trusted server-side
 * operations; immutable returned values can be transferred to other threads.
 * All mutations use a single monotonic registry revision, preventing stale ABA
 * even if a deleted UUID is explicitly reused in this registry lifetime.
 */
public final class SpatialZoneRegistry implements AutoCloseable {

    private static final Comparator<SpatialZone> UUID_ORDER = Comparator.comparing(SpatialZone::id);

    private final Thread owner = Thread.currentThread();
    private final Map<NamespacedId, Cuboid> dimensions;
    private final Map<NamespacedId, ZoneType> types;
    private final int capacity;
    private final long maxVolume;
    private final TreeMap<UUID, SpatialZone> zones = new TreeMap<>();
    private ChunkZoneIndex index;
    private boolean closed;
    private boolean visiting;
    private Revision revision;

    public SpatialZoneRegistry(Map<NamespacedId, Cuboid> dimensions,
            Map<NamespacedId, ZoneType> types, int capacity, long maxVolume) {
        this(dimensions, types, capacity, maxVolume, Revision.INITIAL);
    }

    SpatialZoneRegistry(Map<NamespacedId, Cuboid> dimensions, Map<NamespacedId, ZoneType> types,
            int capacity, long maxVolume, Revision revision) {
        this(new Limits(dimensions, types, capacity, maxVolume), requireNonNull(revision),
                new ChunkZoneIndex(capacity));
    }

    private record Limits(Map<NamespacedId, Cuboid> dimensions, Map<NamespacedId, ZoneType> types,
            int capacity, long maxVolume) {
        private Limits {
            dimensions = Map.copyOf(dimensions);
            types = Map.copyOf(types);
            if (capacity <= 0 || maxVolume <= 0) {
                throw new IllegalArgumentException("Invalid trusted zone limits");
            }
        }
    }

    private SpatialZoneRegistry(Limits limits, Revision revision, ChunkZoneIndex index) {
        this.dimensions = limits.dimensions();
        this.types = limits.types();
        this.capacity = limits.capacity();
        this.maxVolume = limits.maxVolume();
        this.revision = revision;
        this.index = index;
    }

    /** Logical primitive scratch bytes only, excluding reference-bearing registry/index metadata. */
    public static long queryMemoryBytes(int capacity) {
        return (long) capacity * SpatialQueryScratch.BYTES_PER_ZONE;
    }

    /** Maximum logical LRMS bytes for query scratch and chunk membership rows. */
    public static long indexMemoryBytes(int capacity) {
        return queryMemoryBytes(capacity) + SpatialMemberships.bytes(capacity);
    }

    /** Budget refusal is a typed capacity failure, not a partially initialized registry. */
    public static Result<SpatialZoneRegistry, ZoneMutationError> create(
            Map<NamespacedId, Cuboid> dimensions, Map<NamespacedId, ZoneType> types,
            int capacity, long maxVolume, MemoryBudget budget) {
        return createWithRevision(dimensions, types, capacity, maxVolume, Revision.INITIAL, budget);
    }

    private static Result<SpatialZoneRegistry, ZoneMutationError> createWithRevision(
            Map<NamespacedId, Cuboid> dimensions, Map<NamespacedId, ZoneType> types,
            int capacity, long maxVolume, Revision revision, MemoryBudget budget) {
        var limits = new Limits(dimensions, types, capacity, maxVolume);
        requireNonNull(revision);
        return ChunkZoneIndex.create(capacity, budget)
                .map(index -> new SpatialZoneRegistry(limits, revision, index));
    }

    /** Stage and validate a complete replacement before handing it to the caller. */
    public static Result<SpatialZoneRegistry, ZoneMutationError> restore(ZoneArchive archive,
            Map<NamespacedId, Cuboid> dimensions, Map<NamespacedId, ZoneType> types,
            int capacity, long maxVolume) {
        return restore(archive, dimensions, types, capacity, maxVolume,
                new MemoryBudget(indexMemoryBytes(capacity)));
    }

    public static Result<SpatialZoneRegistry, ZoneMutationError> restore(ZoneArchive archive,
            Map<NamespacedId, Cuboid> dimensions, Map<NamespacedId, ZoneType> types,
            int capacity, long maxVolume, MemoryBudget budget) {
        return createWithRevision(dimensions, types, capacity, maxVolume, archive.revision(), budget)
                .andThen(staged -> {
                    boolean retained = false;
                    try {
                        var restored = staged.restoreZones(archive);
                        retained = restored.isOk();
                        return restored;
                    } finally {
                        if (!retained) {
                            staged.close();
                        }
                    }
                });
    }

    private Result<SpatialZoneRegistry, ZoneMutationError> restoreZones(ZoneArchive archive) {
        if (archive.zones().size() > capacity) {
            return err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        var revisions = new HashSet<Revision>();
        for (var zone : archive.zones()) {
            if (zones.containsKey(zone.id())) {
                return err(ZoneMutationError.DUPLICATE_ID);
            }
            if (!validRevisions(zone, archive.revision()) || !revisions.add(zone.revision())) {
                return err(ZoneMutationError.INVALID_REVISION);
            }
            var validation = validate(zone.id(), zone.definition());
            if (validation instanceof Err<ZoneDefinition, ZoneMutationError>(var failure)) {
                return err(failure);
            }
            index.add(zone);
            zones.put(zone.id(), zone);
        }
        return ok(this);
    }

    private static boolean validRevisions(SpatialZone zone, Revision ceiling) {
        long current = zone.revision().value();
        long geometry = zone.geometryRevision().value();
        long content = zone.contentRevision().value();
        return geometry > 0 && current <= ceiling.value()
                && geometry != content && current == Math.max(geometry, content);
    }

    /** Capture on the owner; encode or write the immutable value elsewhere if desired. */
    public ZoneArchive archive() {
        return new ZoneArchive(revision(), snapshot());
    }

    public Revision revision() {
        checkOwner();
        return revision;
    }

    public Option<SpatialZone> find(UUID id) {
        checkOwner();
        return fromNullable(zones.get(requireNonNull(id)));
    }

    /** Stable UUID order, exact dimension and inclusive cuboid intersection. */
    public List<SpatialZone> intersecting(NamespacedId dimension, Cuboid bounds) {
        var matches = new ArrayList<SpatialZone>();
        visitIntersecting(dimension, bounds, matches::add);
        matches.sort(UUID_ORDER);
        return List.copyOf(matches);
    }

    /**
     * Unordered, unique exact matches without materializing a candidate/result list.
     * Owner-thread visitor must not call this registry again while traversal is active.
     */
    public void visitIntersecting(NamespacedId dimension, Cuboid bounds, Consumer<SpatialZone> visitor) {
        checkOwner();
        requireNonNull(dimension);
        requireNonNull(bounds);
        requireNonNull(visitor);
        visiting = true;
        try {
            index.anyCandidate(dimension, bounds, id -> {
                visitMatch(dimension, bounds, visitor, zones.get(id));
                return false;
            }, () -> {
                for (var zone : zones.values()) {
                    visitMatch(dimension, bounds, visitor, zone);
                }
                return false;
            });
        } finally {
            visiting = false;
        }
    }

    private static void visitMatch(NamespacedId dimension, Cuboid bounds, Consumer<SpatialZone> visitor,
            SpatialZone zone) {
        var definition = zone.definition();
        if (definition.dimension().equals(dimension) && definition.bounds().intersects(bounds)) {
            visitor.accept(zone);
        }
    }

    public List<SpatialZone> snapshot() {
        checkOwner();
        return List.copyOf(zones.values());
    }

    public Result<SpatialZone, ZoneMutationError> create(UUID actor, UUID id, ZoneDefinition definition) {
        checkOwner();
        requireNonNull(actor);
        requireNonNull(id);
        requireNonNull(definition);
        if (zones.containsKey(id)) {
            return err(ZoneMutationError.DUPLICATE_ID);
        }
        if (zones.size() >= capacity) {
            return err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        return validate(id, definition).andThen(valid ->
                publish(next -> new SpatialZone(id, actor, valid, next, next, Revision.INITIAL)));
    }

    public Result<SpatialZone, ZoneMutationError> edit(UUID actor, UUID id, Revision expected,
            ZoneDefinition replacement) {
        checkOwner();
        requireNonNull(replacement);
        return authorized(actor, id, expected).andThen(old -> validate(id, replacement)
                .andThen(valid -> publish(next -> new SpatialZone(id, old.owner(), valid,
                        next, next, old.contentRevision()))));
    }

    /** Explicit content refresh intent; geometry and type remain unchanged. */
    public Result<SpatialZone, ZoneMutationError> refresh(UUID actor, UUID id, Revision expected) {
        checkOwner();
        return authorized(actor, id, expected).andThen(old -> publish(next ->
                new SpatialZone(id, old.owner(), old.definition(), next, old.geometryRevision(), next)));
    }

    /** Removes metadata only, never blocks in the world. Returns the removed record. */
    public Result<SpatialZone, ZoneMutationError> remove(UUID actor, UUID id, Revision expected) {
        checkOwner();
        return authorized(actor, id, expected).andThen(old -> nextRevision().map(next -> {
            index.remove(old);
            zones.remove(id);
            revision = next;
            return old;
        }));
    }

    private Result<SpatialZone, ZoneMutationError> authorized(UUID actor, UUID id, Revision expected) {
        requireNonNull(actor);
        requireNonNull(id);
        requireNonNull(expected);
        var zone = zones.get(id);
        if (zone == null) {
            return err(ZoneMutationError.NOT_FOUND);
        }
        if (!zone.owner().equals(actor)) {
            return err(ZoneMutationError.FORBIDDEN);
        }
        if (!zone.revision().equals(expected)) {
            return err(ZoneMutationError.STALE_REVISION);
        }
        return ok(zone);
    }

    private Result<ZoneDefinition, ZoneMutationError> validate(UUID id, ZoneDefinition definition) {
        var world = dimensions.get(definition.dimension());
        if (world == null) {
            return err(ZoneMutationError.UNKNOWN_DIMENSION);
        }
        var type = types.get(definition.type());
        if (type == null) {
            return err(ZoneMutationError.UNKNOWN_TYPE);
        }
        if (!world.contains(definition.bounds().min()) || !world.contains(definition.bounds().max())) {
            return err(ZoneMutationError.OUT_OF_BOUNDS);
        }
        if (!definition.bounds().fitsVolume(maxVolume)) {
            return err(ZoneMutationError.VOLUME_EXCEEDED);
        }
        Predicate<SpatialZone> conflicts = existing -> conflicts(id, definition, type, existing);
        if (index.anyCandidate(definition.dimension(), definition.bounds(),
                candidate -> conflicts.test(zones.get(candidate)), () -> anyConflict(conflicts))) {
            return err(ZoneMutationError.OVERLAP);
        }
        return ok(definition);
    }

    private boolean anyConflict(Predicate<SpatialZone> conflicts) {
        for (var existing : zones.values()) {
            if (conflicts.test(existing)) {
                return true;
            }
        }
        return false;
    }

    private boolean conflicts(UUID id, ZoneDefinition definition, ZoneType type, SpatialZone existing) {
        var other = existing.definition();
        if (existing.id().equals(id) || !other.dimension().equals(definition.dimension())
                || !other.bounds().intersects(definition.bounds())) {
            return false;
        }
        var otherType = types.get(other.type());
        return type.layer().equals(otherType.layer()) && (type.exclusive() || otherType.exclusive());
    }

    private Result<Revision, ZoneMutationError> nextRevision() {
        return revision.next().mapErr(error -> ZoneMutationError.REVISION_EXHAUSTED);
    }

    private Result<SpatialZone, ZoneMutationError> publish(Function<Revision, SpatialZone> build) {
        return nextRevision().map(next -> {
            var zone = build.apply(next);
            var previous = zones.get(zone.id());
            if (previous == null) {
                index.add(zone);
            } else if (!previous.definition().equals(zone.definition())) {
                index.update(previous, zone);
            }
            zones.put(zone.id(), zone);
            revision = next;
            return zone;
        });
    }

    /** Explicit world shutdown; published immutable snapshots remain valid. */
    @Override
    public void close() {
        checkThread();
        checkNotVisiting();
        if (closed) {
            return;
        }
        index.close();
        zones.clear();
        // A closed registry may remain reachable through an old session/access scope.
        // Release the index itself, including HashMap tables and the fixed UUID reference array.
        index = null;
        closed = true;
    }

    private void checkOwner() {
        checkThread();
        checkNotVisiting();
        if (closed) {
            throw new IllegalStateException("Spatial zone registry is closed");
        }
    }

    private void checkNotVisiting() {
        if (visiting) {
            throw new IllegalStateException("Spatial query visitor cannot reenter its registry");
        }
    }

    private void checkThread() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Spatial zone registry belongs to another thread");
        }
    }
}
