package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFamilySnapshot;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthPlanner;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenRegion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthEvent;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthQueue;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenDemographicState;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenomeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineageStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSkillStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenEducation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenEducationStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPartitionPool;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpatialArchive;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpatialPool;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * World-owned spatial citizen lifecycle for the Minecraft Common adapter.
 * All calls are confined to the server owner. This is the new LRSP owner, not
 * a migration reader for the single-store LRCT file. Native movement/terrain
 * validation and projection scheduling remain the caller's responsibility.
 */
public final class WorldSpatialCitizenSession implements AutoCloseable {
    /** Initial production limits; independent partition allocations grow on demand. */
    public static final Configuration RUNTIME_CONFIGURATION = new Configuration(128, 16, 2048,
            new CitizenPartitionPool.Configuration(64, 128, 4096, 65536),
            new CitizenSpatialPool.RouteConfiguration(128, 16384));
    public static final long RUNTIME_MEMORY_BYTES = 24L * 1024 * 1024;
    public static final int MIGRATION_CHUNK_CAPACITY = 32;

    public static long runtimeCheckpointMemoryBytes() {
        var config = RUNTIME_CONFIGURATION;
        return WorldZoneSession.checkpointMemoryBytes(config.partitions() * config.storage().entities()
                + config.birthCapacity() + config.partitions());
    }

    public record Configuration(int partitions, int blocksPerRegion, int birthCapacity,
            CitizenPartitionPool.Configuration storage, CitizenSpatialPool.RouteConfiguration routing) {
        public Configuration {
            requireNonNull(storage);
            requireNonNull(routing);
            if (partitions <= 0 || partitions > CitizenSpatialArchive.MAX_PARTITIONS
                    || blocksPerRegion <= 0 || birthCapacity <= 0
                    || birthCapacity > CitizenSpatialArchive.MAX_PENDING_BIRTHS) {
                throw new IllegalArgumentException("Invalid world citizen limits");
            }
        }
    }

    /** Position commit and spatial relocation are distinct transactions. */
    public record Placement(CitizenPosition.Rest rest, EntityRef reference,
            Option<CitizenSpatialPool.Failure> migrationRefusal) {}

    private final Path path;
    private final WorldSettlementSession settlements;
    private final MemoryScope scope;
    private final PartitionRegistry registry;
    private final ComponentTypeRegistry catalog;
    private final CitizenSpatialPool.ActiveCheckpoint active;
    private final int residentLimit;
    private final MemoryBudget budget;
    private MemoryReservation occupancyReservation;
    private MemoryReservation projectionReservation;
    private List<UUID> projectionOrder;
    private MemoryReservation demographicReservation;
    private List<CitizenPosition.DemographicRow> demographicRows;
    private FamilyFacts cachedFamilyFacts;
    private AgeIndex cachedAges;
    private long pairingCursor;
    private boolean observingPair;
    private boolean dirty;
    private long mutationVersion;
    private Checkpoint outstanding;
    private boolean closed;
    private record OccupiedCell(UUID settlement, BlockPoint point) {}
    private Map<OccupiedCell, Set<UUID>> occupiedCells;

    private WorldSpatialCitizenSession(Path path, WorldSettlementSession settlements, MemoryScope scope,
            PartitionRegistry registry, ComponentTypeRegistry catalog,
            CitizenSpatialPool.ActiveCheckpoint active, boolean dirty, int residentLimit, MemoryBudget budget) {
        this.path = path;
        this.settlements = settlements;
        this.scope = scope;
        this.registry = registry;
        this.catalog = catalog;
        this.active = active;
        this.dirty = dirty;
        this.residentLimit = residentLimit;
        this.budget = budget;
    }

    /** Current-format world startup. Never discard an existing obsolete population implicitly. */
    public static WorldSpatialCitizenSession openRuntime(Path worldRoot, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend) throws IOException {
        requireNonNull(worldRoot);
        var path = worldRoot.resolve("livingrealms-citizens.lrsp");
        if (java.nio.file.Files.notExists(path)
                && !java.nio.file.Files.notExists(worldRoot.resolve("livingrealms-citizens.lrct"))) {
            throw new IOException("Obsolete LRCT citizen archive present; LRSP startup requires an explicit world reset");
        }
        return open(path, settlements, budget, backend, RUNTIME_CONFIGURATION);
    }

    public static WorldSpatialCitizenSession open(Path path, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend, Configuration config) throws IOException {
        requireNonNull(path);
        requireNonNull(settlements);
        requireNonNull(config);
        var builder = new ComponentTypeRegistry.Builder();
        for (var schema : List.of(CitizenPopulation.SCHEMA, CitizenPosition.SCHEMA, CitizenGenomeStorage.SCHEMA,
                CitizenLifeStorage.SCHEMA, CitizenLineageStorage.SCHEMA, CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA)) {
            builder.register(schema).ok().toOptional().orElseThrow();
        }
        var catalog = builder.build(Revision.INITIAL);
        var scope = new MemoryScope(budget, backend);
        boolean committed = false;
        try {
            // Bounded registry slot arena; independent of all resident store scopes.
            var arena = scope.allocateArena(Math.multiplyExact(config.partitions(), 64));
            if (arena.isErr()) throw new IOException("Cannot allocate world citizen partition registry: "
                    + arena.err().toOptional().orElseThrow());
            var registry = initializeRegistry(arena.ok().toOptional().orElseThrow(), config.partitions());
            Result<CitizenSpatialPool.ActiveCheckpoint, CitizenSpatialPool.RestoreFailure> restored;
            boolean missing = false;
            try {
                restored = CitizenSpatialPool.restoreStreamingCheckpoint(path, settlements.registry(), registry,
                        budget, backend, catalog, config.storage(), config.birthCapacity(), config.routing());
            } catch (NoSuchFileException absent) {
                missing = true;
                restored = CitizenSpatialPool.restoreManagedCheckpoint(
                        new CitizenSpatialArchive.Snapshot(config.blocksPerRegion(), List.of()),
                        settlements.registry(), registry, budget, backend, catalog, config.storage(),
                        config.birthCapacity(), config.routing());
            }
            if (restored.isErr()) throw new IOException("Cannot restore spatial citizens: "
                    + restored.err().toOptional().orElseThrow());
            var active = restored.ok().toOptional().orElseThrow();
            int limit = Math.min(config.partitions() * config.storage().entities(), config.routing().maxSlots() / 2);
            boolean published = false;
            try {
                var session = new WorldSpatialCitizenSession(path, settlements, scope, registry, catalog, active, missing, limit, budget);
                if (active.pool().regionWidth() != config.blocksPerRegion()) {
                    throw new IOException("Spatial archive region width differs from configured geometry");
                }
                if ((long) session.count() + session.pendingBirths() > limit) {
                    throw new IOException("Spatial archive residents and pending births exceed configured admission capacity");
                }
                published = true;
                committed = true;
                return session;
            } finally {
                if (!published) active.retire();
            }
        } finally {
            if (!committed) scope.close();
        }
    }

    /** Translate a real LRMS registry allocation refusal at the platform boundary. */
    static PartitionRegistry initializeRegistry(ArenaStorage arena, int partitions) throws IOException {
        var allocated = PartitionRegistry.allocate(arena, partitions);
        if (allocated.isErr()) throw new IOException("Cannot initialize citizen partition registry");
        return allocated.ok().toOptional().orElseThrow();
    }

    private void checkOpen() {
        if (closed) throw new IllegalStateException("World spatial citizen session is closed");
        registry.size();
    }

    /** Demographic observers can read live state, but cannot mutate the current pass. */
    private void checkMutation() {
        checkOpen();
        if (observingPair) throw new IllegalStateException("Reentrant family planning mutation");
        active.requireIdle();
    }

    public Option<EntityRef> referenceFor(UUID citizen) {
        checkOpen();
        return active.pool().referenceFor(citizen);
    }

    public int count() {
        checkOpen();
        return registry.snapshot().stream()
                .mapToInt(partition -> registry.storage(partition).toOptional().orElseThrow().size()).sum();
    }

    public int partitionCount() {
        checkOpen();
        return registry.size();
    }

    public Result<EntityRef, CitizenSpatialPool.Failure> admit(UUID citizen, UUID settlement) {
        checkMutation();
        if (active.demography().reserves(citizen)) return err(CitizenSpatialPool.Admission.DUPLICATE);
        if (availableAdmissionSlots() == 0) return err(capacityRefusal());
        // Reject known-invalid requests before discarding accounted derived views.
        // Keep the pool's existing error precedence and free the optional snapshot
        // before any admission that may actually allocate resident storage.
        if (settlements.registry().find(settlement).isNone()) {
            return err(new CitizenSpatialPool.RegionRejected(
                    CitizenRegion.Rejection.UNKNOWN_SETTLEMENT));
        }
        if (active.pool().referenceFor(citizen).isSome()) return err(CitizenSpatialPool.Admission.DUPLICATE);
        releaseDemographicSnapshot();
        return active.pool().admit(settlements.registry(), citizen, settlement).map(ref -> {
            releaseProjectionOrder();
            markDirty();
            return ref;
        });
    }

    private EcsStorage store(EntityRef ref) {
        var partition = registry.route(ref).toOptional().orElseThrow();
        return registry.storage(partition).toOptional().orElseThrow();
    }

    private CitizenPosition positions(EntityRef ref) {
        return new CitizenPosition(store(ref), catalog);
    }

    public int availableAdmissionSlots() {
        return Math.max(0, residentLimit - count() - pendingBirths());
    }

    private static CitizenSpatialPool.Failure capacityRefusal() {
        return new CitizenSpatialPool.PoolRejected(new CitizenPartitionPool.DirectoryRejected(
                io.github.f000nkkk.livingrealms.core.settlement.CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY));
    }

    public sealed interface CrewFailure permits CrewAdmission, CrewStorage, CrewGenome, CrewLife, CrewLineage {}
    public enum CrewAdmission implements CrewFailure { UNKNOWN_SETTLEMENT, IDENTITY_CONFLICT, CAPACITY }
    public record CrewStorage(CitizenSpatialPool.Failure cause) implements CrewFailure {}
    public record CrewGenome(CitizenGenomeStorage.Failure cause) implements CrewFailure {}
    public record CrewLife(CitizenLifeStorage.Failure cause) implements CrewFailure {}
    public record CrewLineage(CitizenLineageStorage.Failure cause) implements CrewFailure {}

    /** Preflight the complete missing crew. Each newly admitted founder is atomic;
     * a later memory refusal may retain earlier complete founders for an idempotent retry. */
    public Result<Integer, CrewFailure> ensureInitialCrew(UUID settlement) {
        checkMutation();
        requireNonNull(settlement);
        if (settlements.registry().find(settlement).isNone()) return err(CrewAdmission.UNKNOWN_SETTLEMENT);
        int missing = 0;
        for (int i = 0; i < CitizenLifeProfile.FOUNDER_COUNT; i++) {
            var id = CitizenWorldContracts.initialIdentity(settlement, i);
            if (founderIdentityConflict(settlement, id)) return err(CrewAdmission.IDENTITY_CONFLICT);
            if (referenceFor(id).isNone()) missing++;
        }
        if (missing > availableAdmissionSlots()) return err(CrewAdmission.CAPACITY);
        if (missing != 0) releaseDemographicSnapshot();
        for (int i = 0; i < CitizenLifeProfile.FOUNDER_COUNT; i++) {
            var id = CitizenWorldContracts.initialIdentity(settlement, i);
            var existing = referenceFor(id);
            if (existing.isSome()) {
                var repaired = initializeFounder(settlement, id, existing.toOptional().orElseThrow(), i, true);
                if (repaired.isErr()) return err(repaired.err().toOptional().orElseThrow());
                continue;
            }
            int partitionsBefore = partitionCount();
            var admission = active.pool().admit(settlements.registry(), id, settlement);
            if (admission.isErr()) return err(new CrewStorage(admission.err().toOptional().orElseThrow()));
            var ref = admission.ok().toOptional().orElseThrow();
            boolean committed = false;
            try {
                var initialized = initializeFounder(settlement, id, ref, i, false);
                if (initialized.isErr()) return err(initialized.err().toOptional().orElseThrow());
                releaseProjectionOrder();
                markDirty();
                committed = true;
            } finally {
                if (!committed) active.pool().rollbackAdmission(id, ref, partitionsBefore);
            }
        }
        return ok(CitizenLifeProfile.FOUNDER_COUNT);
    }

    /** Validate a proposed founder identity against the actual resident and pending-birth indexes. */
    boolean founderIdentityConflict(UUID settlement, UUID id) {
        checkOpen();
        return active.pool().identity(id).isSomeAnd(identity -> !settlement.equals(identity.settlement()))
                || active.demography().reserves(id);
    }

    /** A repair can commit individual components on an existing row; a new row
     * only becomes a persistent change after the whole founder is initialized. */
    private Result<Boolean, CrewFailure> initializeFounder(UUID settlement, UUID id, EntityRef ref, int index,
            boolean existing) {
        var storage = store(ref);
        var genomes = new CitizenGenomeStorage(storage, catalog);
        var lives = new CitizenLifeStorage(storage, catalog);
        var lineages = new CitizenLineageStorage(storage, catalog);
        if (genomes.genome(ref).isNone()) {
            releaseDemographicSnapshot();
            releaseProjectionOrder();
            var result = genomes.initialize(ref, CitizenGenetics.founder(
                    settlement.getMostSignificantBits() ^ settlement.getLeastSignificantBits(), id));
            if (result.isErr()) return err(new CrewGenome(result.err().toOptional().orElseThrow()));
            if (existing) markDirty();
        }
        if (lives.profile(ref).isNone()) {
            releaseDemographicSnapshot();
            releaseProjectionOrder();
            var result = lives.initialize(ref, CitizenLifeProfile.founder(id, index, day()));
            if (result.isErr()) return err(new CrewLife(result.err().toOptional().orElseThrow()));
            if (existing) markDirty();
        }
        if (lineages.lineage(ref).isNone()) {
            releaseDemographicSnapshot();
            releaseProjectionOrder();
            var result = lineages.initialize(ref, new CitizenLineage.Founder());
            if (result.isErr()) return err(new CrewLineage(result.err().toOptional().orElseThrow()));
            if (existing) markDirty();
        }
        return ok(true);
    }

    /** Direct UUID-routed profile read, no population snapshot. */
    public Option<CitizenAppearance> appearance(UUID citizen) {
        return referenceFor(citizen).andThen(ref -> {
            var storage = store(ref);
            var genome = new CitizenGenomeStorage(storage, catalog).genome(ref);
            var life = new CitizenLifeStorage(storage, catalog).profile(ref);
            if (genome.isNone() || life.isNone() || life.toOptional().orElseThrow().birthDay() > day()) return none();
            return some(CitizenAppearance.derive(genome.toOptional().orElseThrow(), life.toOptional().orElseThrow(), day()));
        });
    }

    /** Current logical work eligibility; never trust a possibly stale native age or scan all residents. */
    public boolean canWork(UUID settlement, UUID citizen) {
        requireNonNull(settlement);
        requireNonNull(citizen);
        return referenceFor(citizen).isSomeAnd(ref -> {
            var storage = store(ref);
            return new CitizenPopulation(storage, catalog).identity(ref)
                    .isSomeAnd(identity -> identity.settlement().equals(settlement))
                    && new CitizenLifeStorage(storage, catalog).profile(ref)
                            .isSomeAnd(life -> life.isAdultAt(day()));
        });
    }

    /** Direct immutable biological profile for bounded native interaction checks. */
    public Option<CitizenLifeProfile> lifeProfile(UUID citizen) {
        return referenceFor(citizen).andThen(ref -> new CitizenLifeStorage(store(ref), catalog).profile(ref));
    }

    /** Direct immutable lineage; no settlement-wide family preview or native chunk load. */
    public Option<CitizenLineage> lineage(UUID citizen) {
        return referenceFor(citizen).andThen(ref -> new CitizenLineageStorage(store(ref), catalog).lineage(ref));
    }

    /** No allocated profile means zero experience for an admitted resident. */
    public Option<CitizenSkills> skills(UUID citizen) {
        return referenceFor(citizen).map(ref ->
                new CitizenSkillStorage(store(ref), catalog).profile(ref).unwrapOr(CitizenSkills.EMPTY));
    }

    /** Direct logical membership; includes unplaced residents and does not load native chunks. */
    public boolean isResident(UUID settlement, UUID citizen) {
        checkOpen();
        requireNonNull(settlement);
        requireNonNull(citizen);
        return active.pool().identity(citizen).isSomeAnd(identity -> settlement.equals(identity.settlement()));
    }

    /** Direct educational evidence; legacy citizens start without recorded credits. */
    public Option<CitizenEducation> education(UUID citizen) {
        return referenceFor(citizen).map(ref -> new CitizenEducationStorage(store(ref), catalog)
                .profile(ref).unwrapOr(CitizenEducation.EMPTY));
    }

    /** Trusted owner-thread award, after a completed work unit has been certified exactly once. */
    public Result<CitizenSkills, CitizenSkillStorage.Failure> awardWork(UUID settlement, UUID citizen,
            CitizenSkills.Trade trade, int amount) {
        checkMutation();
        requireNonNull(settlement);
        requireNonNull(citizen);
        requireNonNull(trade);
        if (amount <= 0) throw new IllegalArgumentException("Invalid work award");
        var identity = active.pool().identity(citizen);
        if (!identity.isSomeAnd(value -> value.settlement().equals(settlement))) {
            return err(CitizenSkillStorage.Admission.NOT_CITIZEN);
        }
        var ref = referenceFor(citizen).toOptional().orElseThrow();
        var storage = new CitizenSkillStorage(store(ref), catalog);
        var before = storage.profile(ref);
        // Skill allocation can require another archetype. Optional derived caches
        // must not take precedence over authoritative resident storage.
        if (before.isNone() && canWork(settlement, citizen)) {
            releaseDemographicSnapshot();
            releaseProjectionOrder();
        }
        return storage.award(ref, trade, amount, day()).map(updated -> {
            if (!before.isSomeAnd(updated::equals)) markDirty();
            return updated;
        });
    }

    /** Trusted completed lesson. Identity and profiles are resolved independently
     * across partitions; this does not dispatch, move or employ the learner. */
    public Result<CitizenSkills, CitizenSkillStorage.Failure> teachSkill(UUID settlement, UUID mentor,
            UUID learner, CitizenSkills.Trade trade) {
        checkMutation();
        requireNonNull(settlement);
        requireNonNull(mentor);
        requireNonNull(learner);
        requireNonNull(trade);
        if (mentor.equals(learner)
                || !active.pool().identity(mentor).isSomeAnd(value -> value.settlement().equals(settlement))) {
            return err(CitizenSkillStorage.Admission.INVALID_MENTOR);
        }
        if (!active.pool().identity(learner).isSomeAnd(value -> value.settlement().equals(settlement))) {
            return err(CitizenSkillStorage.Admission.NOT_CITIZEN);
        }
        var mentorRef = referenceFor(mentor).toOptional().orElseThrow();
        var mentorStore = store(mentorRef);
        var life = new CitizenLifeStorage(mentorStore, catalog).profile(mentorRef);
        if (life.isNone()) return err(CitizenSkillStorage.Admission.INVALID_MENTOR);
        var knowledge = new CitizenSkillStorage(mentorStore, catalog).profile(mentorRef).unwrapOr(CitizenSkills.EMPTY);
        var learnerRef = referenceFor(learner).toOptional().orElseThrow();
        var storage = new CitizenSkillStorage(store(learnerRef), catalog);
        var before = storage.profile(learnerRef);
        if (before.isNone() || new CitizenEducationStorage(store(learnerRef), catalog).profile(learnerRef).isNone()) {
            releaseDemographicSnapshot();
            releaseProjectionOrder();
        }
        return storage.learnWithEducation(learnerRef, trade, life.toOptional().orElseThrow(), knowledge, day()).map(updated -> {
            if (!before.unwrapOr(CitizenSkills.EMPTY).equals(updated)) markDirty();
            return updated;
        });
    }

    /** Authoritative exact rest and membership for one native projection; no settlement snapshot. */
    public boolean matchesRest(UUID settlement, UUID citizen, CitizenPosition.Rest expected) {
        requireNonNull(settlement);
        requireNonNull(citizen);
        requireNonNull(expected);
        return referenceFor(citizen).isSomeAnd(ref -> {
            var storage = store(ref);
            return new CitizenPopulation(storage, catalog).identity(ref)
                    .isSomeAnd(identity -> identity.settlement().equals(settlement))
                    && new CitizenPosition(storage, catalog).rest(ref).isSomeAnd(expected::equals);
        });
    }

    public Option<CitizenPosition.Rest> rest(UUID citizen) {
        return referenceFor(citizen).andThen(ref -> positions(ref).rest(ref));
    }

    /** Conservative policy for the retained Java hash graph, not measured object size. */
    private static final long OCCUPANCY_BYTES_PER_RESIDENT = 512;

    /**
     * Lazily reserve the full logical admission bound before retaining the index.
     * If LRMS cannot grant the reservation, the owner uses authoritative ECS scans
     * instead. No movement or birth is denied merely to maintain a derived cache.
     */
    private boolean ensureOccupancy() {
        if (occupiedCells != null) return true;
        var reserved = budget.reserve(128L + OCCUPANCY_BYTES_PER_RESIDENT * residentLimit);
        if (reserved.isErr()) return false;
        var reservation = reserved.ok().toOptional().orElseThrow();
        occupiedCells = captureReserved(reservation, this::captureOccupancy);
        occupancyReservation = reservation;
        return true;
    }

    private HashMap<OccupiedCell, Set<UUID>> captureOccupancy() {
        var cells = new HashMap<OccupiedCell, Set<UUID>>();
        for (var row : residentLocations()) {
            row.position().map(point -> {
                var identity = row.identity();
                cells.computeIfAbsent(new OccupiedCell(identity.settlement(), point), ignored -> new HashSet<>())
                        .add(identity.citizen());
                return point;
            });
        }
        return cells;
    }

    /** Transfer an already admitted LRMS reservation only after the complete
     * derived view is captured. All three caches use the same rollback rule. */
    static <T> T captureReserved(MemoryReservation reservation, Supplier<T> capture) {
        try {
            return requireNonNull(capture.get());
        } catch (RuntimeException | Error failure) {
            reservation.close();
            throw failure;
        }
    }

    /** Optional cache accounting; zero means checks fall back to authoritative rows. */
    public long occupancyReservedBytes() {
        checkOpen();
        return occupancyReservation == null ? 0 : 128L + OCCUPANCY_BYTES_PER_RESIDENT * residentLimit;
    }

    /** Reclaim derived state without changing the persistent world revision. */
    public void releaseOccupancyIndex() {
        checkOpen();
        if (occupancyReservation != null) {
            occupiedCells = null;
            occupancyReservation.close();
            occupancyReservation = null;
        }
    }

    private void updateOccupancy(UUID citizen, UUID settlement, Option<BlockPoint> previous, Option<BlockPoint> next) {
        if (occupiedCells == null) return;
        previous.map(point -> {
            var key = new OccupiedCell(settlement, point);
            var members = requireNonNull(occupiedCells.get(key));
            members.remove(citizen);
            if (members.isEmpty()) occupiedCells.remove(key);
            return point;
        });
        next.map(point -> {
            occupiedCells.computeIfAbsent(new OccupiedCell(settlement, point), ignored -> new HashSet<>()).add(citizen);
            return point;
        });
    }

    /** True when a different resident occupies the actual destination cell. */
    public boolean prepareTransportOccupancy() {
        checkOpen();
        return ensureOccupancy();
    }

    /** Cache-only lookup for a path reader. Never trigger a world scan per edge. */
    public boolean transportCellFree(UUID settlement, UUID resident, BlockPoint point) {
        checkOpen();
        return occupiedCells != null && occupiedCells.getOrDefault(new OccupiedCell(settlement, point), Set.of())
                .stream().noneMatch(id -> !id.equals(resident));
    }

    private boolean occupiedByOther(UUID settlement, BlockPoint point, UUID citizen) {
        if (ensureOccupancy()) {
            return occupiedCells.getOrDefault(new OccupiedCell(settlement, point), Set.of())
                    .stream().anyMatch(id -> !id.equals(citizen));
        }
        // Allocation refusal must not disable collision checking.
        for (var partition : registry.snapshot()) {
            var positions = new CitizenPosition(registry.storage(partition).toOptional().orElseThrow(), catalog);
            if (positions.occupiedByOther(settlement, point, citizen)) return true;
        }
        return false;
    }

    /** Trusted placement after native terrain checks. A failed migration retains the committed rest. */
    public Result<Placement, CitizenPosition.Failure> placeRest(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest rest, int chunkCapacity) {
        checkMutation();
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Invalid migration chunk capacity");
        var reference = active.pool().referenceFor(citizen);
        if (reference.isNone()) return err(CitizenPosition.Admission.NOT_CITIZEN);
        var old = reference.toOptional().orElseThrow();
        var position = positions(old);
        var previous = position.position(old);
        var settlement = active.pool().identity(citizen).toOptional().orElseThrow().settlement();
        return position.placeRest(settlements.registry(), old, dimension, rest).map(committed -> {
            updateOccupancy(citizen, settlement, previous, some(committed.point()));
            markDirty();
            var moved = synchronize(citizen, chunkCapacity);
            return new Placement(committed, moved.ok().unwrapOr(old), moved.err());
        });
    }

    public record Unplacement(boolean changed, EntityRef reference,
            Option<CitizenSpatialPool.Failure> migrationRefusal) {}

    /** Remove physical rest without destroying identity, genome or lineage. */
    public Result<Unplacement, CitizenPosition.Failure> unplace(UUID citizen, int chunkCapacity) {
        checkMutation();
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Invalid migration chunk capacity");
        var reference = referenceFor(citizen);
        if (reference.isNone()) return err(CitizenPosition.Admission.NOT_CITIZEN);
        var old = reference.toOptional().orElseThrow();
        var position = positions(old);
        var previous = position.position(old);
        var settlement = active.pool().identity(citizen).toOptional().orElseThrow().settlement();
        return position.unplace(old).map(changed -> {
            if (changed) {
                updateOccupancy(citizen, settlement, previous, none());
                markDirty();
            }
            var moved = synchronize(citizen, chunkCapacity);
            return new Unplacement(changed, moved.ok().unwrapOr(old), moved.err());
        });
    }

    /** At most four waiting residents per survey; occupied cells include pending migrations. */
    public CitizenWorldContracts.PlacementReport placeUnassigned(UUID settlement, BlockPoint anchor,
            CitizenSpawnSearch.Reader reader, int chunkCapacity) {
        checkMutation();
        requireNonNull(settlement);
        requireNonNull(anchor);
        requireNonNull(reader);
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Invalid migration chunk capacity");
        var territory = settlements.registry().find(settlement).toOptional().orElseThrow();
        boolean indexed = ensureOccupancy();
        var fallbackCells = new HashSet<BlockPoint>();
        var missing = new ArrayList<UUID>();
        for (var row : settlementLocations(settlement)) {
            if (row.position().isNone()) missing.add(row.identity().citizen());
            else if (!indexed) fallbackCells.add(row.position().toOptional().orElseThrow());
        }
        if (missing.isEmpty()) return new CitizenWorldContracts.PlacementReport(0, 0);
        var surveyed = CitizenSpawnSearch.surveyFounding(territory.territory(), anchor,
                Math.min(missing.size(), CitizenLifeProfile.FOUNDER_COUNT),
                point -> (indexed ? occupiedCells.containsKey(new OccupiedCell(settlement, point))
                        : fallbackCells.contains(point)) ? CitizenSpawnSearch.Observation.BLOCKED : reader.read(point));
        if (surveyed.isErr()) return new CitizenWorldContracts.PlacementReport(0, missing.size());
        int placed = 0;
        for (var point : surveyed.ok().toOptional().orElseThrow().candidates()) {
            var id = missing.get(placed);
            if (placeRest(id, territory.dimension(), new CitizenPosition.Rest(point, 0), chunkCapacity).isErr()) break;
            placed++;
        }
        return new CitizenWorldContracts.PlacementReport(placed, missing.size() - placed);
    }

    /** Revalidate a detached candidate's exact physical rest through current UUID routing. */
    public boolean projectionLocationCurrent(ProjectionCandidate candidate) {
        checkOpen();
        requireNonNull(candidate);
        var identity = candidate.state().identity();
        var actual = active.pool().identity(identity.citizen());
        if (!actual.isSomeAnd(identity::equals)) return false;
        var settlement = settlements.registry().find(identity.settlement()).toOptional().orElseThrow();
        return settlement.dimension().equals(candidate.settlement().dimension())
                && rest(identity.citizen()).equals(candidate.state().rest());
    }

    /** Retry relocation without replaying the physical position change. */
    public Result<EntityRef, CitizenSpatialPool.Failure> synchronize(UUID citizen, int chunkCapacity) {
        checkMutation();
        var before = active.pool().referenceFor(citizen);
        return active.pool().synchronize(settlements.registry(), citizen, chunkCapacity).map(ref -> {
            if (!before.isSomeAnd(ref::equals)) markDirty();
            return ref;
        });
    }

    public record MaintenanceReport(int inspected, int relocated, int refused, int reclaimed) {
        public boolean changed() {
            return relocated != 0 || reclaimed != 0;
        }
    }

    /**
     * Retry region routing for a bounded projection batch, independently of physical movement.
     * Retire at most reclaimBudget empty stores before retrying so a previous migration
     * cannot permanently occupy a partition slot. Refusal leaves the actual rest unchanged.
     */
    public MaintenanceReport maintainSpatial(ProjectionBatch batch, int chunkCapacity, int reclaimBudget) {
        checkMutation();
        requireNonNull(batch);
        if (chunkCapacity <= 0 || reclaimBudget < 0) throw new IllegalArgumentException("Invalid maintenance budget");
        int reclaimed = active.pool().reclaimEmpty(reclaimBudget);
        if (reclaimed != 0) markDirty();
        int inspected = 0;
        int relocated = 0;
        int refused = 0;
        for (var candidate : batch.candidates()) {
            var id = candidate.state().identity().citizen();
            if (!projectionLocationCurrent(candidate)) continue;
            var before = referenceFor(id).toOptional().orElseThrow();
            inspected++;
            var moved = synchronize(id, chunkCapacity);
            if (moved.isErr()) {
                refused++;
            } else if (!before.equals(moved.ok().toOptional().orElseThrow())) {
                relocated++;
            }
        }
        return new MaintenanceReport(inspected, relocated, refused, reclaimed);
    }

    public enum StepFailure { UNKNOWN_CITIZEN, STALE_POSITION, INVALID_STEP, OUTSIDE_TERRITORY, OCCUPIED }

    private enum RestChange { BLOCK_STEP, TERRAIN_STEP, SCAFFOLD, RECOVERY }

    public Result<Placement, StepFailure> step(UUID citizen, NamespacedId dimension,
            BlockPoint expected, BlockPoint destination, int chunkCapacity) {
        return commitStep(citizen, dimension, new CitizenPosition.Rest(expected, 0),
                new CitizenPosition.Rest(destination, 0), chunkCapacity, RestChange.BLOCK_STEP);
    }

    public Result<Placement, StepFailure> stepRest(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination, int chunkCapacity) {
        return commitStep(citizen, dimension, expected, destination, chunkCapacity, RestChange.TERRAIN_STEP);
    }

    public Result<Placement, StepFailure> climbScaffold(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination, int chunkCapacity) {
        return commitStep(citizen, dimension, expected, destination, chunkCapacity, RestChange.SCAFFOLD);
    }

    public Result<Placement, StepFailure> recoverRest(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination, int chunkCapacity) {
        return commitStep(citizen, dimension, expected, destination, chunkCapacity, RestChange.RECOVERY);
    }

    private Result<Placement, StepFailure> commitStep(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination, int chunkCapacity, RestChange change) {
        checkMutation();
        requireNonNull(dimension);
        requireNonNull(expected);
        requireNonNull(destination);
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Invalid migration chunk capacity");
        var reference = referenceFor(citizen);
        if (reference.isNone()) return err(StepFailure.UNKNOWN_CITIZEN);
        var ref = reference.toOptional().orElseThrow();
        if (!positions(ref).rest(ref).isSomeAnd(expected::equals)) return err(StepFailure.STALE_POSITION);
        var from = expected.point();
        var to = destination.point();
        long horizontal = Math.abs((long) to.x() - from.x()) + Math.abs((long) to.z() - from.z());
        double rise = Math.abs(destination.feet().y() - expected.feet().y());
        boolean allowed = switch (change) {
            case BLOCK_STEP -> horizontal == 1 && rise <= 1;
            case TERRAIN_STEP -> horizontal == 1 && rise <= .5;
            case SCAFFOLD -> CitizenStepMotion.onScaffold(expected, destination).isOk();
            case RECOVERY -> !destination.equals(expected) && CitizenSpawnSearch.withinRecovery(from, to);
        };
        if (!allowed) return err(StepFailure.INVALID_STEP);
        var identity = active.pool().identity(citizen).toOptional().orElseThrow();
        var settlement = settlements.registry().find(identity.settlement()).toOptional().orElseThrow();
        if (!settlement.dimension().equals(dimension) || !settlement.territory().contains(to)) {
            return err(StepFailure.OUTSIDE_TERRITORY);
        }
        // A pending migration never changes the committed physical cell.
        if (occupiedByOther(identity.settlement(), to, citizen)) return err(StepFailure.OCCUPIED);
        return ok(placeRest(citizen, dimension, destination, chunkCapacity).ok().toOptional().orElseThrow());
    }

    public long day() {
        checkOpen();
        return active.demography().day();
    }

    /** Cold settlement diagnostic; the queue remains the authoritative source. */
    public int pendingBirthsFor(UUID settlement) {
        checkOpen();
        return active.demography().pendingCountFor(settlement);
    }

    public int countFor(UUID settlement) {
        checkOpen();
        requireNonNull(settlement);
        int count = 0;
        for (var partition : registry.snapshot()) {
            count += new CitizenPopulation(registry.storage(partition).toOptional().orElseThrow(), catalog)
                    .countFor(settlement);
        }
        return count;
    }

    /** Include unplaced family members; retain the bounded display preview. */
    public Option<CitizenFamilySnapshot> family(UUID settlement, UUID citizen) {
        requireNonNull(settlement);
        requireNonNull(citizen);
        checkOpen();
        if (!active.pool().identity(citizen).isSomeAnd(identity -> settlement.equals(identity.settlement()))) return none();
        return CitizenFamilySnapshot.inspectSpatial(settlement, citizen, settlementStates(settlement, false));
    }

    public int pendingBirths() {
        checkOpen();
        return active.demography().pendingCount();
    }

    public Result<CitizenBirthEvent, CitizenDemographicState.Failure> schedule(CitizenBirthEvent event) {
        checkMutation();
        requireNonNull(event);
        if (availableAdmissionSlots() == 0) return err(CitizenDemographicState.Admission.CAPACITY);
        return active.demography().schedule(active.pool(), event).map(scheduled -> {
            var facts = cachedFamilyFacts;
            int pending = pendingBirths();
            // The mutation guard excludes delivery callbacks. Every completed
            // or interrupted delivery retires stale facts before scheduling can
            // resume; a retained index therefore represents the pre-insertion queue.
            if (facts != null) {
                // Insertion adds evidence only. Repeated links are idempotent;
                // a conflict excludes the vertex and all of its partners,
                // independent of which partner was encountered first.
                facts.recordReservation(scheduled.mother(), scheduled.father());
                cachedFamilyFacts = new FamilyFacts(facts.households(), facts.busy(), facts.lastBirth(), pending);
            } else {
                cachedFamilyFacts = null;
            }
            markDirty();
            return scheduled;
        });
    }

    public CitizenBirthQueue.Report advanceDemography(long seed, long targetDay, int budget,
            Predicate<UUID> resourcesAvailable) {
        checkMutation();
        requireNonNull(resourcesAvailable);
        if (budget < 0) throw new IllegalArgumentException("Invalid birth inspection budget");
        advanceClock(targetDay, budget);
        return runBirthPass(budget, () -> active.demography().processBirths(
                active.pool(), settlements.registry(), seed, budget, resourcesAvailable));
    }

    /**
     * A resource observer may read derived views during a birth pass, and
     * an exception may leave earlier births/cancellations committed. Retire
     * views at the mutation boundary even if no final report is returned.
     * Future-only inspections keep their caches and do not scan membership.
     */
    private CitizenBirthQueue.Report runBirthPass(int inspectionBudget,
            java.util.function.Supplier<CitizenBirthQueue.Report> process) {
        if (!active.demography().hasDueWithin(inspectionBudget)) return process.get();
        int residents = count();
        int pending = pendingBirths();
        releaseDemographicSnapshot();
        try {
            return process.get();
        } finally {
            if (count() != residents) {
                releaseProjectionOrder();
                releaseDemographicSnapshot();
            } else if (pendingBirths() != pending) {
                // A cancellation changes household reservations, not resident
                // profiles or the age index. Never keep pre-cancellation facts.
                cachedFamilyFacts = null;
            }
        }
    }

    private void advanceClock(long targetDay, int budget) {
        long old = day();
        active.demography().advanceTo(targetDay);
        // A retry can rotate the persisted cursor, even when no birth completes.
        if (old != targetDay || (budget > 0 && pendingBirths() > 0)) markDirty();
    }

    /** Lightweight placement view; never capture demographic profiles for terrain work. */
    private List<CitizenPosition.Location> residentLocations() {
        checkOpen();
        var rows = new ArrayList<CitizenPosition.Location>();
        for (var partition : registry.snapshot()) {
            rows.addAll(new CitizenPosition(registry.storage(partition).toOptional().orElseThrow(), catalog)
                    .locations().ok().toOptional().orElseThrow());
        }
        rows.sort(Comparator.comparing(row -> row.identity().citizen()));
        return rows;
    }

    /** Capture only the requested settlement before allocating detached location rows. */
    private List<CitizenPosition.Location> settlementLocations(UUID settlement) {
        var rows = new ArrayList<CitizenPosition.Location>();
        for (var partition : registry.snapshot()) {
            rows.addAll(new CitizenPosition(registry.storage(partition).toOptional().orElseThrow(), catalog)
                    .locations(settlement).ok().toOptional().orElseThrow());
        }
        rows.sort(Comparator.comparing(row -> row.identity().citizen()));
        return rows;
    }

    /** Detached demographic facts are independent of rest, routing and the current day. */
    private List<CitizenPosition.DemographicRow> captureDemography(int count) {
        var rows = new ArrayList<CitizenPosition.DemographicRow>(count);
        for (var partition : registry.snapshot()) {
            rows.addAll(new CitizenPosition(registry.storage(partition).toOptional().orElseThrow(), catalog)
                    .demographicSnapshot().ok().toOptional().orElseThrow());
        }
        rows.sort(Comparator.comparing(row -> row.identity().citizen()));
        return List.copyOf(rows);
    }

    /** Conservative policy for the retained Java object graph; not a measured heap size. */
    private static long demographicSnapshotBytes(int count) {
        // Include optional family facts, age transitions and adult views.
        // Unique admitted mothers bound pending events by resident count.
        return 512L + 1536L * count;
    }

    private List<CitizenPosition.DemographicRow> residentDemography() {
        checkOpen();
        int count = count();
        // Also detect a changed membership after an exceptional delivery callback.
        if (demographicRows != null && demographicRows.size() == count) return demographicRows;
        releaseDemographicSnapshot();
        var reserved = budget.reserve(demographicSnapshotBytes(count));
        if (reserved.isErr()) return captureDemography(count);
        var reservation = reserved.ok().toOptional().orElseThrow();
        var rows = captureReserved(reservation, () -> captureDemography(count));
        demographicReservation = reservation;
        demographicRows = rows;
        return rows;
    }

    public long demographicSnapshotReservedBytes() {
        checkOpen();
        return demographicRows == null ? 0 : demographicSnapshotBytes(demographicRows.size());
    }

    /** Dropping derived facts is not a persistent mutation. */
    public void releaseDemographicSnapshot() {
        checkOpen();
        cachedFamilyFacts = null;
        cachedAges = null;
        if (demographicReservation != null) {
            demographicRows = null;
            demographicReservation.close();
            demographicReservation = null;
        }
    }

    /** Cold ration roster; includes unplaced residents, no native entities or profiles. */
    public List<UUID> residentIds(UUID settlement) {
        checkOpen();
        requireNonNull(settlement);
        var ids = new ArrayList<UUID>();
        for (var partition : registry.snapshot()) {
            var storage = registry.storage(partition).toOptional().orElseThrow();
            ids.addAll(new CitizenPopulation(storage, catalog).residentIds(settlement).ok().toOptional().orElseThrow());
        }
        ids.sort(Comparator.naturalOrder());
        return List.copyOf(ids);
    }

    /** Aggregate only identity columns; resource checks never need detached citizen profiles. */
    public Map<UUID, Integer> populationBySettlement() {
        checkOpen();
        var counts = new HashMap<UUID, Integer>();
        for (var partition : registry.snapshot()) {
            var storage = registry.storage(partition).toOptional().orElseThrow();
            var local = new CitizenPopulation(storage, catalog).countBySettlement().ok().toOptional().orElseThrow();
            local.forEach((settlement, count) -> counts.merge(settlement, count, Integer::sum));
        }
        return Map.copyOf(counts);
    }

    /** Logical placement, not the number of loaded native entities. */
    public Map<UUID, CitizenWorldContracts.PopulationStatus> placementBySettlement() {
        checkOpen();
        var counts = new HashMap<UUID, CitizenWorldContracts.PopulationStatus>();
        for (var partition : registry.snapshot()) {
            var storage = registry.storage(partition).toOptional().orElseThrow();
            var local = new CitizenPosition(storage, catalog).placementCounts().ok().toOptional().orElseThrow();
            local.forEach((settlement, status) -> counts.merge(settlement,
                    new CitizenWorldContracts.PopulationStatus(status.placed(), status.waiting()),
                    CitizenWorldContracts.PopulationStatus::plus));
        }
        return Map.copyOf(counts);
    }

    /** Detached, persistently ordered positioned rows, including pending spatial migrations. */
    public List<CitizenPosition.State> positionedCitizens(UUID settlement) {
        requireNonNull(settlement);
        return settlementStates(settlement, true);
    }

    /** Filter borrowed identity columns before detaching local profiles or family lineage. */
    private List<CitizenPosition.State> settlementStates(UUID settlement, boolean positioned) {
        checkOpen();
        var rows = new ArrayList<CitizenPosition.State>();
        for (var partition : registry.snapshot()) {
            var positions = new CitizenPosition(registry.storage(partition).toOptional().orElseThrow(), catalog);
            var captured = positioned ? positions.positionedSnapshot(settlement) : positions.familySnapshot(settlement);
            rows.addAll(captured.ok().toOptional().orElseThrow());
        }
        rows.sort(Comparator.comparing(row -> row.identity().citizen()));
        return List.copyOf(rows);
    }

    public record ProjectionCandidate(SettlementRegistry.Settlement settlement, CitizenPosition.State state) {
        /** Position absence is authoritative, regardless of region or native entity state. */
        public boolean matchesLocation(NamespacedId dimension, BlockPoint point) {
            return settlement.dimension().equals(dimension) && state.position().isSomeAnd(point::equals);
        }
    }

    public record ProjectionBatch(int nextIndex, List<ProjectionCandidate> candidates) {
        public ProjectionBatch {
            candidates = List.copyOf(candidates);
        }
    }

    /** Conservative accounting for the retained UUID objects and list backing storage. */
    private static long projectionOrderBytes(int count) {
        return 128L + 64L * count;
    }

    /** A cold identity-only view, independent of changes to rest, profiles or partition routing. */
    private List<UUID> captureProjectionOrder(int count) {
        var ids = new ArrayList<UUID>(count);
        for (var partition : registry.snapshot()) {
            var population = new CitizenPopulation(registry.storage(partition).toOptional().orElseThrow(), catalog);
            for (var identity : population.snapshot().ok().toOptional().orElseThrow()) {
                ids.add(identity.citizen());
            }
        }
        ids.sort(Comparator.naturalOrder());
        return List.copyOf(ids);
    }

    /**
     * Committed world membership is append-only. A changed count invalidates the
     * derived order; moving, aging or relocating residents cannot invalidate it.
     * Reservation refusal uses a transient identity-only view, never stale IDs.
     */
    private List<UUID> projectionOrder(int count) {
        if (projectionOrder != null && projectionOrder.size() == count) return projectionOrder;
        releaseProjectionOrder();
        var reserved = budget.reserve(projectionOrderBytes(count));
        if (reserved.isErr()) return captureProjectionOrder(count);
        var reservation = reserved.ok().toOptional().orElseThrow();
        var order = captureReserved(reservation, () -> captureProjectionOrder(count));
        projectionReservation = reservation;
        projectionOrder = order;
        return order;
    }

    public long projectionOrderReservedBytes() {
        checkOpen();
        return projectionOrder == null ? 0 : projectionOrderBytes(projectionOrder.size());
    }

    public void releaseProjectionOrder() {
        checkOpen();
        if (projectionReservation != null) {
            projectionOrder = null;
            projectionReservation.close();
            projectionReservation = null;
        }
    }

    /** Capture only the selected live row via its current global UUID route. */
    private CitizenPosition.State projectionState(UUID citizen) {
        var ref = referenceFor(citizen).toOptional().orElseThrow();
        var storage = store(ref);
        var identity = new CitizenPopulation(storage, catalog).identity(ref).toOptional().orElseThrow();
        var rest = new CitizenPosition(storage, catalog).rest(ref);
        return new CitizenPosition.State(identity, rest.map(CitizenPosition.Rest::point),
                new CitizenGenomeStorage(storage, catalog).genome(ref),
                new CitizenLifeStorage(storage, catalog).profile(ref),
                new CitizenLineageStorage(storage, catalog).lineage(ref),
                rest.map(CitizenPosition.Rest::offset).unwrapOr(0),
                new CitizenSkillStorage(storage, catalog).profile(ref),
                new CitizenEducationStorage(storage, catalog).profile(ref));
    }

    /**
     * At most one rotation per invocation, counting unplaced rows against the budget.
     * Reuse an LRMS-accounted UUID order; capture current profiles only for selected residents.
     * Consumers must revalidate detached candidates before committing native mutations.
     */
    public ProjectionBatch projectionBatch(int cursor, int budget) {
        checkOpen();
        if (budget < 0) throw new IllegalArgumentException("Negative projection budget");
        if (budget == 0) return new ProjectionBatch(cursor, List.of());
        int count = count();
        if (count == 0) return new ProjectionBatch(0, List.of());
        var rows = projectionOrder(count);
        int index = Math.floorMod(cursor, rows.size());
        int limit = Math.min(budget, rows.size());
        var candidates = new ArrayList<ProjectionCandidate>(limit);
        for (int i = 0; i < limit; i++) {
            var state = projectionState(rows.get(index));
            var settlement = settlements.registry().find(state.identity().settlement()).toOptional().orElseThrow();
            candidates.add(new ProjectionCandidate(settlement, state));
            index = (index + 1) % rows.size();
        }
        return new ProjectionBatch(index, candidates);
    }

    /**
     * A single transport candidate from the already accounted projection order.
     * Never build a global snapshot or fall back to a transient full-world scan
     * in the transport admission lane. Projection maintenance owns cache renewal.
     */
    public java.util.Optional<ProjectionCandidate> transportCandidate(int index, int observedCount) {
        checkOpen();
        if (index < 0 || index >= observedCount || projectionOrder == null
                || projectionOrder.size() != observedCount || count() != observedCount) {
            return java.util.Optional.empty();
        }
        return resolveTransportCandidate(settlements.registry(), projectionState(projectionOrder.get(index)));
    }

    /** Resolve detached transport state against the supplied authoritative settlement registry. */
    static java.util.Optional<ProjectionCandidate> resolveTransportCandidate(
            SettlementRegistry registry, CitizenPosition.State state) {
        var settlement = registry.find(state.identity().settlement()).toOptional().orElse(null);
        return settlement == null ? java.util.Optional.empty()
                : java.util.Optional.of(new ProjectionCandidate(settlement, state));
    }

    private HashMap<UUID, Integer> pendingBySettlement() {
        return new HashMap<>(active.demography().pendingBySettlement());
    }

    private static final class Households {
        private final Map<UUID, UUID> partners = new HashMap<>();
        private final HashSet<UUID> conflicts = new HashSet<>();

        void link(UUID first, UUID second) {
            linkOne(first, second);
            linkOne(second, first);
        }

        private void linkOne(UUID citizen, UUID partner) {
            var previous = partners.putIfAbsent(citizen, partner);
            if (previous != null && !previous.equals(partner)) {
                conflicts.add(citizen);
                conflicts.add(previous);
                conflicts.add(partner);
            }
        }

        boolean allows(UUID first, UUID second) {
            return !first.equals(second) && !conflicts.contains(first) && !conflicts.contains(second)
                    && partners.getOrDefault(first, second).equals(second)
                    && partners.getOrDefault(second, first).equals(first);
        }
    }

    private record FamilyFacts(Households households, HashSet<UUID> busy,
            Map<UUID, Long> lastBirth, int pendingCount) {
        void recordReservation(UUID mother, UUID father) {
            busy.add(mother);
            households.link(mother, father);
        }
    }

    /** Retain only facts tied to the currently retained demographic snapshot.
     * Pending-first link order is preserved when rebuilding the index. */
    private FamilyFacts familyFacts(List<CitizenPosition.DemographicRow> rows) {
        int pendingCount = pendingBirths();
        // A retained fact index belongs to the current retained rows: replacing
        // or refusing that snapshot clears both derived indexes before capture.
        if (cachedFamilyFacts != null && cachedFamilyFacts.pendingCount() == pendingCount) return cachedFamilyFacts;
        var index = new Households();
        var busy = new HashSet<UUID>();
        var lastBirth = new HashMap<UUID, Long>();
        for (var event : active.demography().snapshot()) {
            busy.add(event.mother());
            index.link(event.mother(), event.father());
        }
        for (var row : rows) {
            // Lineage alone is evidence, even when the child's life is absent.
            if (row.lineage().toOptional().orElse(null) instanceof CitizenLineage.Parents parents) {
                index.link(parents.mother(), parents.father());
                row.life().inspect(life -> lastBirth.merge(parents.mother(), life.birthDay(), Math::max));
            }
        }
        var facts = new FamilyFacts(index, busy, lastBirth, pendingCount);
        if (demographicRows == rows) cachedFamilyFacts = facts;
        return facts;
    }

    public boolean householdAllows(UUID first, UUID second) {
        requireNonNull(first);
        requireNonNull(second);
        return familyFacts(residentDemography()).households().allows(first, second);
    }

    public sealed interface ConceptionFailure permits ConceptionPlanning, ConceptionQueue {}
    public record ConceptionPlanning(CitizenSpatialPool.BirthFailure cause) implements ConceptionFailure {}
    public record ConceptionQueue(CitizenDemographicState.Failure cause) implements ConceptionFailure {}

    /** Caller supplies trusted household and resource approval. Biological checks are shared with delivery. */
    public Result<CitizenBirthEvent, ConceptionFailure> scheduleBirth(long seed, UUID mother, UUID father,
            boolean resourcesAvailable) {
        checkMutation();
        requireNonNull(mother);
        requireNonNull(father);
        if (mother.equals(father)) return err(new ConceptionPlanning(
                new CitizenSpatialPool.BirthPlanning(CitizenBirthPlanner.Failure.SAME_PARENT)));
        var identity = active.pool().identity(mother);
        if (identity.isNone()) return err(new ConceptionPlanning(CitizenSpatialPool.BirthAdmission.UNKNOWN_PARENT));
        var event = CitizenBirthEvent.schedule(identity.toOptional().orElseThrow().settlement(), mother, father, day());
        return active.pool().planBirth(settlements.registry(), seed, day(), event, resourcesAvailable)
                .<ConceptionFailure>mapErr(ConceptionPlanning::new)
                .andThen(ignored -> schedule(event).mapErr(ConceptionQueue::new));
    }

    private record AdultCandidates(List<CitizenPopulation.Identity> mothers,
            Map<UUID, List<UUID>> fathersBySettlement) {}

    /** Every resident belongs to exactly one category, including incomplete profiles. */
    public record AgePopulation(int infants, int children, int adolescents, int adults,
            int elders, int notYetBorn, int unknown) {}

    private record AgeTransition(long day, CitizenPosition.DemographicRow row, int category) {}

    /** One next transition per resident; a day jump consumes all crossed
     * boundaries. Only complete adult profiles enter the pairing view. */
    private static final class AgeIndex {
        private static final CitizenLifeProfile.Stage[] STAGES = CitizenLifeProfile.Stage.values();
        private static final int UNKNOWN = 0;
        private static final int FUTURE = 1;
        private static final int FIRST_STAGE = 2;
        private static final int ADULT = FIRST_STAGE + CitizenLifeProfile.Stage.ADULT.ordinal();
        private final Map<UUID, int[]> counts = new HashMap<>();
        private final TreeMap<UUID, CitizenPosition.DemographicRow> adults = new TreeMap<>();
        private final PriorityQueue<AgeTransition> transitions = new PriorityQueue<>(
                Comparator.comparingLong(AgeTransition::day)
                        .thenComparing(event -> event.row().identity().citizen()));
        private AdultCandidates view;

        AgeIndex(List<CitizenPosition.DemographicRow> rows, long now) {
            for (var row : rows) {
                int category = initialCategory(row, now);
                counts.computeIfAbsent(row.identity().settlement(), ignored -> new int[FIRST_STAGE + STAGES.length])
                        [category]++;
                if (category == ADULT) addAdult(row);
                enqueueNext(row, category);
            }
        }

        private static int initialCategory(CitizenPosition.DemographicRow row, long now) {
            if (row.life().isNone()) return UNKNOWN;
            long born = row.life().toOptional().orElseThrow().birthDay();
            for (int i = STAGES.length - 1; i >= 0; i--) {
                // The world clock is nonnegative. Avoid overflowing age subtraction.
                if (born <= now - STAGES[i].startAgeDays()) return FIRST_STAGE + i;
            }
            return FUTURE;
        }

        private void enqueueNext(CitizenPosition.DemographicRow row, int category) {
            if (category == UNKNOWN || category == FIRST_STAGE + STAGES.length - 1) return;
            int next = category + 1;
            int age = STAGES[next - FIRST_STAGE].startAgeDays();
            long born = row.life().toOptional().orElseThrow().birthDay();
            if (born <= Long.MAX_VALUE - age) transitions.add(new AgeTransition(born + age, row, next));
        }

        private void addAdult(CitizenPosition.DemographicRow row) {
            if (row.hasGenome() && row.lineage().isSome()) {
                adults.put(row.identity().citizen(), row);
                view = null;
            }
        }

        void advance(long now) {
            while (!transitions.isEmpty() && transitions.peek().day() <= now) {
                var event = transitions.remove();
                var row = event.row();
                int category = event.category();
                var local = counts.get(row.identity().settlement());
                local[category - 1]--;
                local[category]++;
                if (category == ADULT) addAdult(row);
                if (category == ADULT + 1 && adults.remove(row.identity().citizen()) != null) view = null;
                enqueueNext(row, category);
            }
        }

        Map<UUID, AgePopulation> population() {
            var result = new HashMap<UUID, AgePopulation>();
            counts.forEach((settlement, n) -> result.put(settlement, new AgePopulation(
                    n[2], n[3], n[4], n[5], n[6], n[FUTURE], n[UNKNOWN])));
            return Map.copyOf(result);
        }

        AdultCandidates candidates() {
            if (view == null) {
                var mothers = new ArrayList<CitizenPopulation.Identity>();
                var fathers = new HashMap<UUID, List<UUID>>();
                for (var row : adults.values()) {
                    var identity = row.identity();
                    if (row.life().toOptional().orElseThrow().sex() == CitizenLifeProfile.Sex.FEMALE) {
                        mothers.add(identity);
                    } else {
                        fathers.computeIfAbsent(identity.settlement(), ignored -> new ArrayList<>())
                                .add(identity.citizen());
                    }
                }
                fathers.replaceAll((settlement, ids) -> List.copyOf(ids));
                view = new AdultCandidates(List.copyOf(mothers), Map.copyOf(fathers));
            }
            return view;
        }
    }

    private AgeIndex ageIndex(List<CitizenPosition.DemographicRow> rows, long now) {
        // residentDemography clears the age index before any replacement or fallback.
        if (cachedAges != null) {
            cachedAges.advance(now);
            return cachedAges;
        }
        var index = new AgeIndex(rows, now);
        if (demographicRows == rows) cachedAges = index;
        return index;
    }

    /** Detached stage counts, including unplaced residents and partial profiles. */
    public Map<UUID, AgePopulation> agePopulationBySettlement() {
        return ageIndex(residentDemography(), day()).population();
    }

    public record PairingReport(int inspected, int scheduled) {}

    /** One cold demographic snapshot per planning pass; only settlement-local pairs consume budget. */
    public PairingReport planFamilies(long seed, int budget, BiPredicate<UUID, UUID> householdEligible,
            Predicate<UUID> resourcesAvailable) {
        return planFamilies(seed, budget, householdEligible, resourcesAvailable, ignored -> {});
    }

    /** The internal observer runs only after a successful reservation. */
    private PairingReport planFamilies(long seed, int budget, BiPredicate<UUID, UUID> householdEligible,
            Predicate<UUID> resourcesAvailable, Consumer<UUID> reserved) {
        checkMutation();
        requireNonNull(householdEligible);
        requireNonNull(resourcesAvailable);
        if (budget < 0) throw new IllegalArgumentException("Negative pairing budget");
        if (budget == 0) return new PairingReport(0, 0);
        long now = day();
        // A full world cannot reserve a conception. Do not detach demographic
        // facts or pending events just to discover that no slot is available.
        int slots = availableAdmissionSlots();
        if (slots == 0) return new PairingReport(0, 0);
        var rows = residentDemography();
        var facts = familyFacts(rows);
        var index = facts.households();
        var busy = facts.busy();
        var lastBirth = facts.lastBirth();
        var adults = ageIndex(rows, now).candidates();
        var mothers = new ArrayList<>(adults.mothers());
        var fathersBySettlement = adults.fathersBySettlement();
        // Build ranges only for mothers currently able to conceive. Cooldown
        // cannot change during this pass; busy can grow on successful reservations.
        mothers.removeIf(mother -> {
            if (!fathersBySettlement.containsKey(mother.settlement()) || busy.contains(mother.citizen())) return true;
            Long previous = lastBirth.get(mother.citizen());
            return previous != null && now - previous < CitizenWorldContracts.BIRTH_COOLDOWN_DAYS;
        });
        // Preserve the relative UUID order of the remaining local pairs. Prefix
        // ends are strictly increasing, so the cursor seeks without enumerating pairs.
        if (mothers.isEmpty()) return new PairingReport(0, 0);
        var pairEnds = new long[mothers.size()];
        long pairs = 0;
        for (int i = 0; i < mothers.size(); i++) {
            pairs += fathersBySettlement.get(mothers.get(i).settlement()).size();
            pairEnds[i] = pairs;
        }
        int inspected = 0;
        int scheduled = 0;
        while (inspected < Math.min(pairs, budget) && scheduled < slots) {
            long ordinal = Math.floorMod(pairingCursor, pairs);
            pairingCursor = (ordinal + 1) % pairs;
            inspected++;
            int motherIndex = Arrays.binarySearch(pairEnds, ordinal + 1);
            if (motherIndex < 0) motherIndex = -motherIndex - 1;
            var mother = mothers.get(motherIndex);
            var fathers = fathersBySettlement.get(mother.settlement());
            long start = pairEnds[motherIndex] - fathers.size();
            UUID maternal = mother.citizen();
            UUID paternal = fathers.get((int) (ordinal - start));
            if (busy.contains(maternal)) continue;
            if (!index.allows(maternal, paternal) || !observePair(maternal, paternal, mother.settlement(),
                    householdEligible, resourcesAvailable)) continue;
            if (scheduleBirth(seed, maternal, paternal, true).isOk()) {
                // The scheduling path updates retained facts. A transient
                // planning view (memory refusal) still needs its own update.
                // Re-applying the same link is harmless for a shared view.
                facts.recordReservation(maternal, paternal);
                reserved.accept(mother.settlement());
                scheduled++;
            }
        }
        return new PairingReport(inspected, scheduled);
    }

    /** Both external predicates share the read-only boundary, including exceptional exits. */
    private boolean observePair(UUID mother, UUID father, UUID settlement,
            BiPredicate<UUID, UUID> householdEligible, Predicate<UUID> resourcesAvailable) {
        observingPair = true;
        try {
            return householdEligible.test(mother, father) && resourcesAvailable.test(settlement);
        } finally {
            observingPair = false;
        }
    }

    public record DemographyReport(CitizenBirthQueue.Report births, PairingReport pairs) {}

    /** Trusted inventory observation is read once per settlement per cycle.
     * Delivery and conception each capture phase-local demand, then adjust it
     * only for committed outcomes. Callbacks are trusted read-only observers. */
    public DemographyReport simulateDay(long seed, long targetDay, int eventBudget, int pairBudget,
            Function<UUID, CitizenWorldContracts.ResourceObservation> observations,
            BiPredicate<UUID, UUID> householdEligible) {
        checkMutation();
        requireNonNull(observations);
        requireNonNull(householdEligible);
        if (eventBudget < 0 || pairBudget < 0 || targetDay < day()) {
            throw new IllegalArgumentException("Invalid demographic cycle");
        }
        var observed = new HashMap<UUID, CitizenWorldContracts.ResourceObservation>();
        advanceClock(targetDay, eventBudget);
        // No census or queue aggregation until a candidate actually needs supply.
        // The first delivery read precedes any outcome; subsequent delivery demand
        // is maintained by the core. Conception refreshes only changed counts.
        class Demand {
            private Map<UUID, Integer> residents;
            private HashMap<UUID, Integer> reservations;

            CitizenResourcePolicy.Supply supply(UUID settlement) {
                if (residents == null) residents = populationBySettlement();
                if (reservations == null) reservations = pendingBySettlement();
                var observation = observed.computeIfAbsent(settlement, id -> requireNonNull(observations.apply(id)));
                return new CitizenResourcePolicy.Supply(observation.verified(), observation.foodUnits(),
                        observation.beds(), residents.getOrDefault(settlement, 0),
                        reservations.getOrDefault(settlement, 0));
            }

            void reserved(UUID settlement) {
                reservations.merge(settlement, 1, Integer::sum);
            }
        }
        var demand = new Demand();
        var deliveries = runBirthPass(eventBudget, () -> active.demography().processBirthsWithSupply(
                active.pool(), settlements.registry(), seed, eventBudget, demand::supply));
        if (pairBudget == 0) return new DemographyReport(deliveries, new PairingReport(0, 0));
        if (deliveries.completed() != 0) demand.residents = null;
        if (deliveries.completed() != 0 || deliveries.cancelled() != 0) demand.reservations = null;
        var pairs = planFamilies(seed, pairBudget, householdEligible,
                settlement -> CitizenResourcePolicy.conception(demand.supply(settlement))
                        == CitizenResourcePolicy.Decision.AVAILABLE,
                demand::reserved);
        return new DemographyReport(deliveries, pairs);
    }

    private void markDirty() {
        mutationVersion = Math.incrementExact(mutationVersion);
        dirty = true;
    }

    /** Conservative detached graph accounting, including partition metadata. */
    public Result<Option<Checkpoint>, MemoryError> prepareCheckpoint(MemoryBudget budget) throws IOException {
        checkOpen();
        if (observingPair) throw new IOException("Family planning observation still in progress");
        requireNonNull(budget);
        if (outstanding != null) throw new IllegalStateException("Spatial checkpoint already outstanding");
        if (!dirty) return ok(none());
        long bytes = WorldZoneSession.checkpointMemoryBytes(count() + pendingBirths() + partitionCount());
        var reserved = budget.reserve(bytes);
        if (reserved.isErr()) return err(reserved.err().toOptional().orElseThrow());
        var reservation = reserved.ok().toOptional().orElseThrow();
        boolean retained = false;
        try {
            var ticket = new Checkpoint(path, reservation, mutationVersion, active.snapshot());
            outstanding = ticket;
            retained = true;
            return ok(some(ticket));
        } finally {
            if (!retained) reservation.close();
        }
    }

    /**
     * Owner-only completion or cancellation. Waits for an in-progress write, if any.
     * A stale successful write does not acknowledge newer world mutations.
     */
    public boolean finishCheckpoint(Checkpoint ticket) {
        return finishCheckpoint(ticket, true);
    }

    /** The world coordinator may withhold acknowledgement after a failed directory barrier. */
    boolean finishCheckpoint(Checkpoint ticket, boolean durable) {
        checkMutation();
        if (ticket == null || ticket != outstanding) throw new IllegalArgumentException("Foreign spatial checkpoint");
        boolean written = ticket.release();
        outstanding = null;
        if (written && durable && mutationVersion == ticket.version) dirty = false;
        return written;
    }

    boolean belongsTo(WorldSettlementSession session) {
        return settlements == session;
    }

    Path archiveDirectory() {
        return path.toAbsolutePath().normalize().getParent();
    }

    /** Detached immutable LRSP data; the worker never accesses live ECS memory. */
    public static final class Checkpoint {
        private final Path path;
        private final MemoryReservation reservation;
        private final long version;
        private CitizenSpatialArchive.Snapshot snapshot;
        private boolean attempted;
        private boolean written;

        private Checkpoint(Path path, MemoryReservation reservation, long version,
                CitizenSpatialArchive.Snapshot snapshot) {
            this.path = path;
            this.reservation = reservation;
            this.version = version;
            this.snapshot = snapshot;
        }

        /** Single attempt; the owner must finish the ticket even when writing fails. */
        public synchronized void write() throws IOException {
            if (snapshot == null || attempted) throw new IllegalStateException("Spatial checkpoint unavailable");
            attempted = true;
            CitizenSpatialArchive.save(path, snapshot);
            written = true;
        }

        private synchronized boolean release() {
            snapshot = null;
            reservation.close();
            return written;
        }
    }

    public boolean isDirty() {
        checkOpen();
        return dirty;
    }

    /** No dirty acknowledgement until the atomic current-format save succeeds. */
    public boolean checkpoint() throws IOException {
        checkMutation();
        if (outstanding != null) throw new IllegalStateException("Spatial checkpoint already outstanding");
        if (!dirty) return false;
        active.saveStreaming(path);
        dirty = false;
        return true;
    }

    /** Close is teardown only; caller explicitly checkpoints before world shutdown. */
    @Override
    public void close() {
        if (closed) return;
        // Reject reentrant shutdown before cancelling a detached checkpoint or
        // releasing any derived reservation. The active birth pass owns the pool.
        checkMutation();
        if (outstanding != null) finishCheckpoint(outstanding);
        releaseProjectionOrder();
        releaseDemographicSnapshot();
        releaseOccupancyIndex();
        active.retire();
        scope.close();
        closed = true;
    }
}
