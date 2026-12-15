package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionState;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Owner-local storage locality coordinator. Owns an initially empty pool;
 * callers may edit resident profiles/positions through the borrowed stores,
 * but must not change identities, partition membership or lifecycle directly.
 * A missing region represents unplaced residents, never a world coordinate.
 * A committed position may temporarily differ from storage locality if migration
 * is refused; synchronize is retryable and never rewrites physical position.
 */
public final class CitizenSpatialPool {
    public sealed interface Failure permits PoolRejected, RegionRejected, Admission {}
    public record PoolRejected(CitizenPartitionPool.Failure cause) implements Failure {}
    public record RegionRejected(CitizenRegion.Rejection cause) implements Failure {}
    public enum Admission implements Failure { UNKNOWN_CITIZEN, DUPLICATE }

    private final PartitionRegistry registry;
    private final ComponentTypeRegistry catalog;
    private final CitizenPartitionPool pool;
    private final int width;
    private final Map<PartitionRef, Option<CitizenRegion>> localities = new HashMap<>();
    // One entry per nonfull store, never per citizen. Name order matches PartitionRegistry.snapshot().
    private final Map<Option<CitizenRegion>, NavigableSet<PartitionRef>> available = new HashMap<>();
    private ManagedRoutes managedRoutes;

    public CitizenSpatialPool(PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, CitizenPartitionPool.Configuration configuration, int blocksPerRegion) {
        this(registry, budget, backend, catalog, configuration, blocksPerRegion, none());
    }

    /** Supply a caller-owned empty LRMS index for direct global UUID routing. */
    public CitizenSpatialPool(PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, CitizenPartitionPool.Configuration configuration, int blocksPerRegion,
            CitizenIdentityIndex routes) {
        this(registry, budget, backend, catalog, configuration, blocksPerRegion,
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(requireNonNull(routes)));
    }

    private CitizenSpatialPool(PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, CitizenPartitionPool.Configuration configuration, int blocksPerRegion,
            Option<CitizenIdentityIndex> routes) {
        if (blocksPerRegion <= 0) throw new IllegalArgumentException("Invalid region width");
        this.registry = requireNonNull(registry);
        this.catalog = requireNonNull(catalog);
        var position = catalog.find(CitizenPosition.SCHEMA.id()).toOptional().orElseThrow(
                () -> new IllegalArgumentException("Citizen position schema is not registered"));
        if (!position.schema().equals(CitizenPosition.SCHEMA)) {
            throw new IllegalArgumentException("Incompatible citizen position schema");
        }
        width = blocksPerRegion;
        pool = new CitizenPartitionPool(registry, budget, backend, catalog, configuration, routes);
    }

    public sealed interface RestoreFailure permits ProvisionRejected, ResidentRejected, ComponentRejected, DemographyRejected {}
    public record ProvisionRejected(CitizenPartitionPool.Failure cause) implements RestoreFailure {}
    public record ResidentRejected(CitizenPartitionPool.Failure cause) implements RestoreFailure {}
    public record ComponentRejected(CitizenArchiveFile.RestoreFailure cause) implements RestoreFailure {}

    /**
     * Restore a validated resident checkpoint into an exclusively owned empty registry.
     * No partial pool is returned. The caller must not observe or mutate the registry
     * during this cold owner-local transaction. Handles are rebuilt, not deserialized.
     * Saved locality can intentionally lag the committed position until synchronize.
     */
    public static Result<CitizenSpatialPool, RestoreFailure> restore(CitizenSpatialArchive.Snapshot snapshot,
            SettlementRegistry settlements, PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, CitizenPartitionPool.Configuration configuration) throws java.io.IOException {
        CitizenSpatialArchive.validate(snapshot);
        if (snapshot.day() != 0 || !snapshot.births().isEmpty()) {
            throw new java.io.IOException("Use restoreCheckpoint for demographic state");
        }
        return restoreResidents(snapshot, settlements, registry, budget, backend, catalog, configuration, none());
    }

    public record RestoredCheckpoint(CitizenSpatialPool pool, long day, java.util.List<CitizenBirthEvent> births) {
        public RestoredCheckpoint {
            requireNonNull(pool);
            births = java.util.List.copyOf(births);
        }
    }

    /** Restore residents and return the validated demographic state to its independent owner. */
    public static Result<RestoredCheckpoint, RestoreFailure> restoreCheckpoint(CitizenSpatialArchive.Snapshot snapshot,
            SettlementRegistry settlements, PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, CitizenPartitionPool.Configuration configuration) throws java.io.IOException {
        CitizenSpatialArchive.validate(snapshot);
        return restoreResidents(snapshot, settlements, registry, budget, backend, catalog, configuration, none())
                .map(restored -> new RestoredCheckpoint(restored, snapshot.day(), snapshot.births()));
    }

    public record DemographyRejected(CitizenDemographicState.Failure cause) implements RestoreFailure {}
    public record ActiveCheckpoint(CitizenSpatialPool pool, CitizenDemographicState demography) {
        /** Capture both owners at the same confined lifecycle boundary. */
        public CitizenSpatialArchive.Snapshot snapshot() throws java.io.IOException {
            // The session marks its revision before processing due events.
            // A reentrant capture must not acknowledge that revision while
            // the rest of the pass can still commit births or cancellations.
            demography.detachedCheckpointReady();
            return pool.snapshot(demography.day(), demography.snapshot());
        }

        /** Owner-local atomic save without a population-sized detached checkpoint. */
        public void saveStreaming(java.nio.file.Path path) throws java.io.IOException {
            pool.saveStreaming(path, demography);
        }

        /** Reject lifecycle transitions while a demographic callback owns the pool. */
        public void requireIdle() {
            demography.checkpointReady();
        }

        /**
         * Terminal owner-local teardown without persisting or performing gameplay
         * deaths. The caller still owns the partition registry arena and any
         * externally supplied route arena. All resident stores are retired.
         */
        public void retire() {
            requireIdle();
            demography.close();
            pool.rollbackStagedResidents();
            if (pool.managedRoutes != null) pool.closeManagedRoutes();
        }
    }

    /**
     * Stage the active LRMS queue before restoring residents. The caller owns
     * the returned pool and demographic scope separately; neither escapes on failure.
     */
    public static Result<ActiveCheckpoint, RestoreFailure> restoreActiveCheckpoint(
            CitizenSpatialArchive.Snapshot snapshot, SettlementRegistry settlements, PartitionRegistry registry,
            MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog,
            CitizenPartitionPool.Configuration configuration, int birthCapacity) throws java.io.IOException {
        return restoreActiveCheckpoint(snapshot, settlements, registry, budget, backend, catalog,
                configuration, birthCapacity, none());
    }

    /**
     * Restore an active checkpoint with direct global UUID routing. The supplied
     * empty index remains caller-owned and must outlive the restored pool.
     * Its capacity is checked before any queue or resident storage is allocated.
     */
    public static Result<ActiveCheckpoint, RestoreFailure> restoreActiveCheckpoint(
            CitizenSpatialArchive.Snapshot snapshot, SettlementRegistry settlements, PartitionRegistry registry,
            MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog,
            CitizenPartitionPool.Configuration configuration, int birthCapacity,
            CitizenIdentityIndex routes) throws java.io.IOException {
        return restoreActiveCheckpoint(snapshot, settlements, registry, budget, backend, catalog,
                configuration, birthCapacity, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(requireNonNull(routes)));
    }

    private static Result<ActiveCheckpoint, RestoreFailure> restoreActiveCheckpoint(
            CitizenSpatialArchive.Snapshot snapshot, SettlementRegistry settlements, PartitionRegistry registry,
            MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog,
            CitizenPartitionPool.Configuration configuration, int birthCapacity,
            Option<CitizenIdentityIndex> routes) throws java.io.IOException {
        CitizenSpatialArchive.validate(snapshot);
        if (routes.isSome()) {
            var index = routes.toOptional().orElseThrow();
            if (index.size() != 0) throw new IllegalArgumentException("Global citizen route index must be empty");
            int residents = snapshot.partitions().stream().mapToInt(partition -> partition.citizens().size()).sum();
            if (residents > index.capacity()) {
                return err(new ResidentRejected(new CitizenPartitionPool.DirectoryRejected(
                        CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY)));
            }
        }
        var opened = CitizenDemographicState.open(budget, backend, birthCapacity, snapshot.day(), snapshot.births());
        if (opened.isErr()) return err(new DemographyRejected(opened.err().toOptional().orElseThrow()));
        var demographic = opened.ok().toOptional().orElseThrow();
        boolean committed = false;
        try {
            var restored = restoreResidents(snapshot, settlements, registry, budget, backend, catalog, configuration, routes);
            if (restored.isErr()) return err(restored.err().toOptional().orElseThrow());
            var result = new ActiveCheckpoint(restored.ok().toOptional().orElseThrow(), demographic);
            committed = true;
            return ok(result);
        } finally {
            if (!committed) demographic.close();
        }
    }

    /** Both bounds are powers of two and describe table slots, not live residents. */
    public record RouteConfiguration(int initialSlots, int maxSlots) {
        public RouteConfiguration {
            CitizenIdentityIndex.memoryBytes(initialSlots);
            CitizenIdentityIndex.memoryBytes(maxSlots);
            if (initialSlots > maxSlots) throw new IllegalArgumentException("Invalid route growth bounds");
        }
    }

    /**
     * Restore a spatial checkpoint with internally owned global routing memory.
     * Choose the smallest permitted table that fits all saved residents. Future
     * admissions can double it up to maxSlots; both tables are charged during
     * a rehash. Close managed routes only after removing and reclaiming all stores.
     */
    public static Result<ActiveCheckpoint, RestoreFailure> restoreManagedCheckpoint(
            CitizenSpatialArchive.Snapshot snapshot, SettlementRegistry settlements, PartitionRegistry registry,
            MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog,
            CitizenPartitionPool.Configuration configuration, int birthCapacity,
            RouteConfiguration routing) throws java.io.IOException {
        CitizenSpatialArchive.validate(snapshot);
        requireNonNull(routing);
        int residents = snapshot.partitions().stream().mapToInt(partition -> partition.citizens().size()).sum();
        if (residents > routing.maxSlots() / 2) return err(new ResidentRejected(routeLimit()));
        int slots = routing.initialSlots();
        while (slots / 2 < residents) slots *= 2;
        var scope = new MemoryScope(budget, backend);
        boolean committed = false;
        try {
            var arena = scope.allocateArena(CitizenIdentityIndex.memoryBytes(slots));
            if (arena.isErr()) return err(new ProvisionRejected(new CitizenPartitionPool.MemoryRejected(
                    arena.err().toOptional().orElseThrow())));
            var index = CitizenIdentityIndex.allocate(arena.ok().toOptional().orElseThrow(), slots);
            if (index.isErr()) return err(new ProvisionRejected(new CitizenPartitionPool.DirectoryRejected(
                    new CitizenPartitionDirectory.AllocationRejected(index.err().toOptional().orElseThrow()))));
            var restored = restoreActiveCheckpoint(snapshot, settlements, registry, budget, backend, catalog,
                    configuration, birthCapacity, index.ok().toOptional().orElseThrow());
            if (restored.isErr()) return restored;
            restored.ok().toOptional().orElseThrow().pool().managedRoutes =
                    new ManagedRoutes(budget, backend, scope, slots, routing.maxSlots());
            committed = true;
            return restored;
        } finally {
            if (!committed) scope.close();
        }
    }

    /**
     * Restore directly from a single open LRSP stream. Only one decoded LRCT
     * partition and one birth event are detached at a time. Global identity
     * validation uses staged ECS and LRMS indexes, not a population-sized map.
     * The caller must exclusively own the empty registry until this returns.
     */
    public static Result<ActiveCheckpoint, RestoreFailure> restoreStreamingCheckpoint(
            java.nio.file.Path path, SettlementRegistry settlements, PartitionRegistry registry,
            MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog,
            CitizenPartitionPool.Configuration configuration, int birthCapacity,
            RouteConfiguration routing) throws java.io.IOException {
        requireNonNull(routing);
        requireNonNull(settlements);
        if (registry.size() != 0) throw new IllegalArgumentException("Citizen pool requires an empty registry");
        if (birthCapacity <= 0 || birthCapacity > CitizenSpatialArchive.MAX_PENDING_BIRTHS) {
            throw new IllegalArgumentException("Invalid birth capacity");
        }
        try (var reader = new CitizenSpatialArchive.Reader(path)) {
            var scope = new MemoryScope(budget, backend);
            CitizenSpatialPool restored = null;
            CitizenDemographicState demographic = null;
            boolean committed = false;
            try {
                int slots = routing.initialSlots();
                var arena = scope.allocateArena(CitizenIdentityIndex.memoryBytes(slots));
                if (arena.isErr()) return err(new ProvisionRejected(new CitizenPartitionPool.MemoryRejected(
                        arena.err().toOptional().orElseThrow())));
                var index = CitizenIdentityIndex.allocate(arena.ok().toOptional().orElseThrow(), slots);
                if (index.isErr()) return err(new ProvisionRejected(new CitizenPartitionPool.DirectoryRejected(
                        new CitizenPartitionDirectory.AllocationRejected(index.err().toOptional().orElseThrow()))));
                restored = new CitizenSpatialPool(registry, budget, backend, catalog, configuration, reader.width,
                        index.ok().toOptional().orElseThrow());
                restored.managedRoutes = new ManagedRoutes(budget, backend, scope, slots, routing.maxSlots());
                int residents = 0;
                while (reader.remainingPartitions > 0) {
                    var saved = reader.readPartition();
                    for (var state : saved.citizens()) {
                        if (restored.referenceFor(state.identity().citizen()).isSome()) {
                            throw new java.io.IOException("Duplicate global citizen identity");
                        }
                    }
                    var result = restored.restorePartition(saved, settlements, true);
                    if (result.isErr()) return err(result.err().toOptional().orElseThrow());
                    residents += saved.citizens().size();
                }
                reader.readDemography();
                if (reader.remainingBirths > CitizenSpatialArchive.MAX_PARTITIONS
                        * CitizenPopulation.MAX_ADMISSION_ROWS - residents) {
                    throw new java.io.IOException("Spatial archive capacity overcommitted by pending births");
                }
                if (reader.remainingBirths > birthCapacity) {
                    return err(new DemographyRejected(CitizenDemographicState.Admission.CAPACITY));
                }
                var opened = CitizenDemographicState.open(budget, backend, birthCapacity, reader.day, java.util.List.of());
                if (opened.isErr()) return err(new DemographyRejected(opened.err().toOptional().orElseThrow()));
                demographic = opened.ok().toOptional().orElseThrow();
                while (reader.remainingBirths > 0) {
                    var result = demographic.restoreEvent(restored, reader.readBirth());
                    if (result.isErr()) throw new java.io.IOException("Inconsistent pending spatial birth: "
                            + result.err().toOptional().orElseThrow());
                }
                reader.finish();
                // Closing the file is part of the transaction, before publication.
                reader.close();
                var result = new ActiveCheckpoint(restored, demographic);
                committed = true;
                return ok(result);
            } finally {
                if (!committed) {
                    try {
                        if (demographic != null) demographic.close();
                    } finally {
                        if (restored == null) {
                            scope.close();
                        } else {
                            restored.rollbackStagedResidents();
                            restored.closeManagedRoutes();
                        }
                    }
                }
            }
        }
    }

    /** Roll back one bounded store at a time, even if the source file is corrupt. */
    private void rollbackStagedResidents() {
        for (var partition : registry.snapshot()) {
            var store = registry.storage(partition).toOptional().orElseThrow();
            var references = new CitizenPopulation(store, catalog).referenceIndex().ok().toOptional().orElseThrow();
            for (var entry : references.entrySet()) {
                if (!pool.remove(entry.getKey(), entry.getValue())) {
                    throw new IllegalStateException("Spatial restore rollback invariant violated");
                }
            }
        }
        reclaimEmpty(registry.size());
    }

    private static CitizenPartitionPool.Failure routeLimit() {
        return new CitizenPartitionPool.DirectoryRejected(CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY);
    }

    private static final class ManagedRoutes {
        private final MemoryBudget budget;
        private final MemoryBackend backend;
        private final int maximum;
        private MemoryScope scope;
        private int slots;

        private ManagedRoutes(MemoryBudget budget, MemoryBackend backend, MemoryScope scope, int slots, int maximum) {
            this.budget = budget;
            this.backend = backend;
            this.scope = scope;
            this.slots = slots;
            this.maximum = maximum;
        }

        private Result<Boolean, CitizenPartitionPool.Failure> grow(CitizenPartitionPool pool) {
            if (slots == maximum) return err(routeLimit());
            int next = slots * 2;
            var replacement = new MemoryScope(budget, backend);
            boolean committed = false;
            try {
                var arena = replacement.allocateArena(CitizenIdentityIndex.memoryBytes(next));
                if (arena.isErr()) return err(new CitizenPartitionPool.MemoryRejected(arena.err().toOptional().orElseThrow()));
                var expanded = pool.growGlobalRoutes(arena.ok().toOptional().orElseThrow(), next);
                if (expanded.isErr()) return err(expanded.err().toOptional().orElseThrow());
                var retired = scope;
                scope = replacement;
                slots = next;
                committed = true;
                retired.close();
                return ok(true);
            } finally {
                if (!committed) replacement.close();
            }
        }
    }

    /** Terminal operation for managed routing; the caller separately closes demography. */
    public void closeManagedRoutes() {
        if (managedRoutes == null) throw new IllegalStateException("Global routes are not managed here");
        if (registry.size() != 0) throw new IllegalStateException("Reclaim resident partitions before closing routes");
        managedRoutes.scope.close();
    }

    private Result<Boolean, CitizenPartitionPool.Failure> ensureRouteCapacity() {
        if (pool.hasRouteCapacity()) return ok(true);
        if (managedRoutes == null) return err(routeLimit());
        return managedRoutes.grow(pool);
    }

    private static Result<CitizenSpatialPool, RestoreFailure> restoreResidents(CitizenSpatialArchive.Snapshot snapshot,
            SettlementRegistry settlements, PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, CitizenPartitionPool.Configuration configuration,
            Option<CitizenIdentityIndex> routes) {
        requireNonNull(settlements);
        var restored = new CitizenSpatialPool(registry, budget, backend, catalog, configuration, snapshot.blocksPerRegion(), routes);
        boolean committed = false;
        try {
            for (var saved : snapshot.partitions()) {
                var result = restored.restorePartition(saved, settlements, false);
                if (result.isErr()) return err(result.err().toOptional().orElseThrow());
            }
            committed = true;
            return ok(restored);
        } finally {
            if (!committed) restored.rollbackRestore(snapshot);
        }
    }

    private Result<Boolean, RestoreFailure> restorePartition(CitizenSpatialArchive.Partition saved,
            SettlementRegistry settlements, boolean streaming) {
        var provisioned = pool.provision();
        if (provisioned.isErr()) return err(new ProvisionRejected(provisioned.err().toOptional().orElseThrow()));
        var partition = provisioned.ok().toOptional().orElseThrow();
        localities.put(partition, saved.locality());
        var store = registry.storage(partition).toOptional().orElseThrow();
        var positions = new CitizenPosition(store, catalog);
        for (var state : saved.citizens()) {
            var identity = state.identity();
            if (streaming) {
                var capacity = ensureRouteCapacity();
                if (capacity.isErr()) return err(new ResidentRejected(capacity.err().toOptional().orElseThrow()));
            }
            var admission = pool.admitTo(partition, settlements, identity.citizen(), identity.settlement());
            if (admission.isErr()) return err(new ResidentRejected(admission.err().toOptional().orElseThrow()));
            var components = CitizenArchiveFile.restoreComponents(store, catalog, positions, settlements,
                    admission.ok().toOptional().orElseThrow(), state);
            if (components.isErr()) return err(new ComponentRejected(components.err().toOptional().orElseThrow()));
        }
        refreshAvailability(partition);
        return ok(true);
    }

    private void rollbackRestore(CitizenSpatialArchive.Snapshot snapshot) {
        // The input UUIDs have already been globally validated. Reuse them
        // rather than retaining a second population-sized map of references.
        for (var partition : snapshot.partitions()) {
            for (var state : partition.citizens()) {
                var citizen = state.identity().citizen();
                var reference = pool.referenceFor(citizen);
                if (reference.isSome()) pool.remove(citizen, reference.toOptional().orElseThrow());
            }
        }
        reclaimEmpty(registry.size());
    }

    /** Outer absence means no managed store; inner absence means unplaced locality. */
    /** Region geometry of the active checkpoint; independent of the current native configuration. */
    public int regionWidth() {
        registry.size();
        return width;
    }

    public Option<Option<CitizenRegion>> locality(PartitionRef partition) {
        registry.size();
        var location = localities.get(requireNonNull(partition));
        return location == null ? none() : io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(location);
    }

    /** Cold explicit global index growth; the caller retires the previous arena on success. */
    public Result<CitizenIdentityIndex, Failure> growGlobalRoutes(ArenaStorage arena, int slots) {
        if (managedRoutes != null) throw new IllegalStateException("Managed routes grow automatically");
        return pool.growGlobalRoutes(arena, slots).mapErr(PoolRejected::new);
    }

    public Option<EntityRef> referenceFor(UUID citizen) {
        return pool.referenceFor(citizen);
    }

    /** Read actual membership without exposing mutable storage or detached population scans. */
    public Option<CitizenPopulation.Identity> identity(UUID citizen) {
        return pool.referenceFor(citizen).andThen(reference -> {
            var partition = registry.route(reference).toOptional().orElseThrow();
            var store = registry.storage(partition).toOptional().orElseThrow();
            return new CitizenPopulation(store, catalog).identity(reference);
        });
    }

    public sealed interface BirthFailure permits BirthAdmission, BirthPlanning, BirthStorage, BirthComponents {}
    public enum BirthAdmission implements BirthFailure { DUPLICATE_CHILD, UNKNOWN_PARENT, INCOMPLETE_PARENT, WRONG_SETTLEMENT }
    public record BirthPlanning(CitizenBirthPlanner.Failure cause) implements BirthFailure {}
    public record BirthStorage(CitizenPartitionPool.Failure cause) implements BirthFailure {}
    public record BirthComponents(CitizenArchiveFile.RestoreFailure cause) implements BirthFailure {}

    /** Resolve biological parents and ancestry across all owned partitions. */
    Result<CitizenBirthPlanner.Newborn, BirthFailure> completeBirth(SettlementRegistry settlements,
            long seed, long day, CitizenBirthEvent event, boolean resourcesAvailable) {
        return planBirth(settlements, seed, day, event, resourcesAvailable)
                .andThen(child -> commitNewborn(settlements, child).map(reference -> child));
    }

    /** Read-only biological and membership preflight, shared by conception and delivery. */
    public Result<CitizenBirthPlanner.Newborn, BirthFailure> planBirth(SettlementRegistry settlements,
            long seed, long day, CitizenBirthEvent event, boolean resourcesAvailable) {
        registry.size();
        requireNonNull(settlements);
        requireNonNull(event);
        if (referenceFor(event.id()).isSome()) return err(BirthAdmission.DUPLICATE_CHILD);
        var maternal = referenceFor(event.mother());
        var paternal = referenceFor(event.father());
        if (maternal.isNone() || paternal.isNone()) return err(BirthAdmission.UNKNOWN_PARENT);
        var mother = birthParent(maternal.toOptional().orElseThrow());
        var father = birthParent(paternal.toOptional().orElseThrow());
        if (mother.isNone() || father.isNone()) return err(BirthAdmission.INCOMPLETE_PARENT);
        var first = mother.toOptional().orElseThrow();
        var second = father.toOptional().orElseThrow();
        if (!event.settlement().equals(first.settlement()) || !event.settlement().equals(second.settlement())
                || settlements.find(event.settlement()).isNone()) return err(BirthAdmission.WRONG_SETTLEMENT);
        return CitizenBirthPlanner.plan(seed, day, event.id(), first, second, resourcesAvailable, this::lineage)
                .mapErr(BirthPlanning::new);
    }

    private io.github.f000nkkk.livingrealms.core.ecs.EcsStorage storeFor(EntityRef reference) {
        return registry.storage(registry.route(reference).toOptional().orElseThrow()).toOptional().orElseThrow();
    }

    private Option<CitizenBirthPlanner.Parent> birthParent(EntityRef reference) {
        var store = storeFor(reference);
        var identity = new CitizenPopulation(store, catalog).identity(reference).toOptional().orElseThrow();
        var life = new CitizenLifeStorage(store, catalog).profile(reference);
        var genome = new CitizenGenomeStorage(store, catalog).genome(reference);
        if (life.isNone() || genome.isNone()) return none();
        return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(new CitizenBirthPlanner.Parent(
                identity.citizen(), identity.settlement(), life.toOptional().orElseThrow(), genome.toOptional().orElseThrow()));
    }

    private Option<CitizenLineage> lineage(UUID citizen) {
        return referenceFor(citizen).andThen(reference ->
                new CitizenLineageStorage(storeFor(reference), catalog).lineage(reference));
    }

    /**
     * No partial newborn escapes. Try only unplaced stores, then at most one
     * new store. A failed component initialization rolls back the UUID and row;
     * existing stores may retain reusable empty chunks under their own budget.
     */
    private Result<EntityRef, BirthFailure> commitNewborn(SettlementRegistry settlements,
            CitizenBirthPlanner.Newborn child) {
        var capacity = ensureRouteCapacity();
        if (capacity.isErr()) return err(new BirthStorage(capacity.err().toOptional().orElseThrow()));
        for (var partition : availableIn(none())) {
            if (!registry.state(partition).isSomeAnd(PartitionState.ACTIVE::equals)) continue;
            var result = initializeNewborn(partition, settlements, child);
            if (result.isOk()) {
                refreshAvailability(partition);
                return result;
            }
            if (!result.isErrAnd(CitizenSpatialPool::retryableBirth)) return result;
        }
        var provisioned = pool.provision();
        if (provisioned.isErr()) return err(new BirthStorage(provisioned.err().toOptional().orElseThrow()));
        var partition = provisioned.ok().toOptional().orElseThrow();
        boolean committed = false;
        try {
            var result = initializeNewborn(partition, settlements, child);
            if (result.isOk()) {
                localities.put(partition, none());
                refreshAvailability(partition);
                committed = true;
            }
            return result;
        } finally {
            if (!committed) pool.reclaimEmpty(partition);
        }
    }

    private static boolean retryableBirth(BirthFailure failure) {
        if (failure instanceof BirthStorage(var cause)) {
            return cause instanceof CitizenPartitionPool.DirectoryRejected(var refusal)
                    && CitizenPartitionDirectory.resourceRefusal(refusal);
        }
        return failure instanceof BirthComponents;
    }

    private Result<EntityRef, BirthFailure> initializeNewborn(PartitionRef partition,
            SettlementRegistry settlements, CitizenBirthPlanner.Newborn child) {
        var admission = pool.admitTo(partition, settlements, child.id(), child.settlement());
        if (admission.isErr()) return err(new BirthStorage(admission.err().toOptional().orElseThrow()));
        var reference = admission.ok().toOptional().orElseThrow();
        boolean committed = false;
        try {
            var store = storeFor(reference);
            var state = new CitizenPosition.State(new CitizenPopulation.Identity(child.id(), child.settlement()), none(),
                    io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(child.genome()),
                    io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(child.life()),
                    io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(child.lineage()));
            var components = CitizenArchiveFile.restoreComponents(store, catalog, new CitizenPosition(store, catalog),
                    settlements, reference, state);
            if (components.isErr()) return err(new BirthComponents(components.err().toOptional().orElseThrow()));
            committed = true;
            return ok(reference);
        } finally {
            if (!committed && !pool.remove(child.id(), reference)) {
                throw new IllegalStateException("Newborn rollback invariant violated");
            }
        }
    }

    public Result<EntityRef, Failure> admit(SettlementRegistry settlements, UUID citizen, UUID settlement) {
        registry.size();
        if (requireNonNull(settlements).find(settlement).isNone()) {
            return err(new RegionRejected(CitizenRegion.Rejection.UNKNOWN_SETTLEMENT));
        }
        if (pool.referenceFor(citizen).isSome()) return err(Admission.DUPLICATE);
        var capacity = ensureRouteCapacity();
        if (capacity.isErr()) return err(new PoolRejected(capacity.err().toOptional().orElseThrow()));
        return inLocality(none(), partition -> pool.admitTo(partition, settlements, citizen, settlement),
                cause -> cause instanceof CitizenPartitionPool.DirectoryRejected(var refusal)
                        && CitizenPartitionDirectory.resourceRefusal(refusal));
    }

    /** Read actual committed ECS identity and position before choosing a storage destination. */
    public Result<EntityRef, Failure> synchronize(SettlementRegistry settlements, UUID citizen, int chunkCapacity) {
        registry.size();
        requireNonNull(settlements);
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Invalid migration chunk capacity");
        var reference = pool.referenceFor(citizen);
        if (reference.isNone()) return err(Admission.UNKNOWN_CITIZEN);
        var current = reference.toOptional().orElseThrow();
        var source = registry.route(current).toOptional().orElseThrow();
        var storage = registry.storage(source).toOptional().orElseThrow();
        var identity = new CitizenPopulation(storage, catalog).identity(current).toOptional().orElseThrow();
        var position = new CitizenPosition(storage, catalog).position(current);
        var resolved = CitizenRegion.resolve(settlements, new CitizenPosition.State(identity, position), width);
        Option<CitizenRegion> desired;
        if (resolved.isOk()) {
            desired = resolved.ok();
        } else if (resolved.isErrAnd(CitizenRegion.Rejection.UNPLACED::equals)) {
            desired = none();
        } else {
            return err(new RegionRejected(resolved.err().toOptional().orElseThrow()));
        }
        if (desired.equals(localities.get(source))) return ok(current);
        return inLocality(desired, partition -> pool.migrate(citizen, partition, chunkCapacity)
                        .mapErr(CitizenPartitionPool.DirectoryRejected::new),
                cause -> cause instanceof CitizenPartitionPool.DirectoryRejected(var refusal)
                        && CitizenPartitionDirectory.retryableMigration(refusal))
                .map(moved -> {
                    refreshAvailability(source);
                    return moved;
                });
    }

    private Result<EntityRef, Failure> inLocality(Option<CitizenRegion> locality,
            Function<PartitionRef, Result<EntityRef, CitizenPartitionPool.Failure>> action,
            Predicate<CitizenPartitionPool.Failure> retryable) {
        for (var partition : availableIn(locality)) {
            if (!registry.state(partition).isSomeAnd(PartitionState.ACTIVE::equals)) continue;
            var result = action.apply(partition);
            if (result.isOk()) {
                refreshAvailability(partition);
                return result.mapErr(PoolRejected::new);
            }
            if (!result.isErrAnd(retryable)) return result.mapErr(PoolRejected::new);
        }
        return pool.provision().<Failure>mapErr(PoolRejected::new).andThen(partition -> {
            boolean committed = false;
            try {
                var result = action.apply(partition);
                if (result.isOk()) {
                    localities.put(partition, locality);
                    refreshAvailability(partition);
                    committed = true;
                }
                return result.mapErr(PoolRejected::new);
            } finally {
                if (!committed) pool.reclaimEmpty(partition);
            }
        });
    }

    /** Capture detached metadata in registry order at an owner-local lifecycle boundary. */
    public CitizenSpatialArchive.Snapshot snapshot() throws java.io.IOException {
        return snapshot(0, java.util.List.of());
    }

    /** Capture the independently owned demographic queue at the same owner-local boundary. */
    public CitizenSpatialArchive.Snapshot snapshot(long day, java.util.List<CitizenBirthEvent> births)
            throws java.io.IOException {
        registry.size();
        if (registry.size() > CitizenSpatialArchive.MAX_PARTITIONS) {
            throw new java.io.IOException("Too many citizen partitions");
        }
        var partitions = new java.util.ArrayList<CitizenSpatialArchive.Partition>();
        for (var partition : registry.snapshot()) {
            partitions.add(capturePartition(partition));
        }
        var snapshot = new CitizenSpatialArchive.Snapshot(width, partitions, day, births);
        CitizenSpatialArchive.validate(snapshot);
        return snapshot;
    }

    private CitizenSpatialArchive.Partition capturePartition(PartitionRef partition) throws java.io.IOException {
        var locality = localities.get(partition);
        if (locality == null) throw new java.io.IOException("Unmanaged citizen partition");
        var store = registry.storage(partition).toOptional().orElseThrow();
        var states = new CitizenPosition(store, catalog).snapshot();
        if (states.isErr()) throw new java.io.IOException("Citizen partition cannot be captured");
        return new CitizenSpatialArchive.Partition(locality, states.ok().toOptional().orElseThrow());
    }

    /**
     * The owner confines ECS and demography for the entire synchronous write.
     * Only the bounded partition list of references and one decoded partition
     * are retained; the live route index is the global uniqueness authority.
     */
    private void saveStreaming(java.nio.file.Path path, CitizenDemographicState demographic) throws java.io.IOException {
        var partitions = registry.snapshot();
        if (partitions.size() > CitizenSpatialArchive.MAX_PARTITIONS) {
            throw new java.io.IOException("Too many citizen partitions");
        }
        demographic.checkpointReady();
        io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile.replace(requireNonNull(path), output -> {
            var writer = new CitizenSpatialArchive.Writer(output, width, partitions.size());
            int residents = 0;
            for (var partition : partitions) {
                var saved = capturePartition(partition);
                for (var state : saved.citizens()) {
                    var id = state.identity().citizen();
                    var reference = referenceFor(id);
                    if (reference.isNone() || !registry.route(reference.toOptional().orElseThrow()).isSomeAnd(partition::equals)) {
                        throw new java.io.IOException("Inconsistent global citizen route");
                    }
                }
                writer.writePartition(saved);
                residents += saved.citizens().size();
            }
            int pending = demographic.pendingCount();
            if (pending > CitizenSpatialArchive.MAX_PARTITIONS * CitizenPopulation.MAX_ADMISSION_ROWS - residents) {
                throw new java.io.IOException("Spatial archive capacity overcommitted by pending births");
            }
            writer.writeDemography(demographic.day(), pending);
            demographic.writePending(this, writer);
            writer.finish();
        });
    }

    /**
     * Read-only candidate iteration; callers immediately return after a successful
     * mutation. A refused memory allocation leaves a nonfull store eligible for retry.
     */
    private Iterable<PartitionRef> availableIn(Option<CitizenRegion> locality) {
        var candidates = available.get(locality);
        return candidates == null ? List.of() : candidates;
    }

    private void refreshAvailability(PartitionRef partition) {
        var locality = localities.get(partition);
        if (locality == null) throw new IllegalStateException("Missing citizen locality");
        if (pool.hasResidentCapacity(partition)) {
            available.computeIfAbsent(locality, ignored -> new TreeSet<>(Comparator.comparing(PartitionRef::name)))
                    .add(partition);
        } else {
            removeAvailability(locality, partition);
        }
    }

    private void removeAvailability(Option<CitizenRegion> locality, PartitionRef partition) {
        var candidates = available.get(locality);
        if (candidates != null) {
            candidates.remove(partition);
            if (candidates.isEmpty()) available.remove(locality);
        }
    }

    public boolean remove(UUID citizen, EntityRef expected) {
        var partition = registry.route(requireNonNull(expected));
        if (!pool.remove(citizen, expected)) return false;
        refreshAvailability(partition.toOptional().orElseThrow());
        return true;
    }

    /**
     * Roll back an unpublished admission on the same owner thread. A store
     * provisioned by this admission is empty again and must be retired; an
     * existing store remains reusable. No other resident may be admitted
     * between the caller's partition count and this rollback.
     */
    public void rollbackAdmission(UUID citizen, EntityRef expected, int partitionsBefore) {
        var partition = registry.route(expected).toOptional().orElseThrow();
        if (!remove(citizen, expected)) throw new IllegalStateException("Citizen admission rollback failed");
        if (registry.size() > partitionsBefore) {
            if (!pool.reclaimEmpty(partition)) throw new IllegalStateException("Admission store rollback failed");
            removeAvailability(localities.remove(partition), partition);
        }
    }

    /** Reclaim at most limit empty partitions; retire their locality metadata together. */
    public int reclaimEmpty(int limit) {
        registry.size();
        if (limit < 0) throw new IllegalArgumentException("Negative reclamation limit");
        int reclaimed = 0;
        for (var partition : registry.snapshot()) {
            if (reclaimed == limit) break;
            if (pool.reclaimEmpty(partition)) {
                removeAvailability(localities.remove(partition), partition);
                reclaimed++;
            }
        }
        return reclaimed;
    }
}
