package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenArchiveFile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenomeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineageStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthPlanner;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** First-slice logical population; owner confined, one bounded ECS store. */
public final class WorldCitizenSession implements AutoCloseable {

    public static final int CAPACITY = CitizenPopulation.MAX_ADMISSION_ROWS;
    public static final int ARENA_BYTES = 65536;
    public static final int INITIAL_CREW = CitizenLifeProfile.FOUNDER_COUNT;
    private static final String INITIAL_ID_PREFIX = "livingrealms:initial_citizen:v1:";

    private final Path path;
    private final WorldSettlementSession settlements;
    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final CitizenPosition positions;
    private final CitizenGenomeStorage genomes;
    private final CitizenLifeStorage lives;
    private final CitizenLineageStorage lineages;
    private Revision revision = Revision.INITIAL;
    private Revision savedRevision = Revision.INITIAL;

    private WorldCitizenSession(Path path, WorldSettlementSession settlements, EcsStorage storage,
            ComponentTypeRegistry catalog) {
        this.path = path;
        this.settlements = settlements;
        this.storage = storage;
        population = new CitizenPopulation(storage, catalog);
        positions = new CitizenPosition(storage, catalog);
        genomes = new CitizenGenomeStorage(storage, catalog);
        lives = new CitizenLifeStorage(storage, catalog);
        lineages = new CitizenLineageStorage(storage, catalog);
    }

    /** Only absent files initialize empty; corrupt or orphaned records fail startup. */
    public static WorldCitizenSession open(Path path, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend) throws IOException {
        return open(path, settlements, budget, backend, ARENA_BYTES);
    }

    /** Explicit arena limit for constrained hosts and allocation-failure regression tests. */
    static WorldCitizenSession open(Path path, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend, int arenaBytes) throws IOException {
        requireNonNull(path);
        requireNonNull(settlements);
        List<CitizenPosition.State> states;
        try {
            states = CitizenArchiveFile.load(path);
        } catch (NoSuchFileException missing) {
            states = List.of();
        }
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(CitizenPopulation.SCHEMA);
        builder.register(CitizenPosition.SCHEMA);
        builder.register(CitizenGenomeStorage.SCHEMA);
        builder.register(CitizenLifeStorage.SCHEMA);
        builder.register(CitizenLineageStorage.SCHEMA);
        var catalog = builder.build(Revision.INITIAL);
        var restored = CitizenArchiveFile.restore(states, settlements.registry(), budget, backend,
                arenaBytes, CAPACITY, catalog);
        if (restored instanceof Err(var failure)) {
            throw new IOException("Cannot restore logical citizens: " + failure);
        }
        var store = restored.ok().toOptional().orElseThrow();
        return new WorldCitizenSession(path, settlements, store, catalog);
    }

    /** Trusted server action; this session is the only structural admission owner. */
    public Result<EntityRef, CitizenPopulation.Failure> admit(UUID citizen, UUID settlement) {
        var next = revision.next().ok().toOptional().orElseThrow();
        return population.admit(settlements.registry(), citizen, settlement).map(reference -> {
            revision = next;
            return reference;
        });
    }

    /** Stable initial identities make an explicit retry safe after a partial save. */
    static UUID initialIdentity(UUID settlement, int index) {
        return UUID.nameUUIDFromBytes((INITIAL_ID_PREFIX + settlement + ":" + index).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Cold, owner-only admission. Validate the entire missing set before writing.
     * Expected capacity and identity conflicts never partially admit a crew.
     * A later allocation rejection may retain admitted rows; explicit retry is idempotent.
     */
    public Result<Integer, CitizenPopulation.Failure> ensureInitialCrew(UUID settlement) {
        requireNonNull(settlement);
        if (settlements.registry().find(settlement).isNone()) {
            return err(CitizenPopulation.Admission.UNKNOWN_SETTLEMENT);
        }
        var existing = population.snapshot().ok().toOptional().orElseThrow();
        var byId = new HashMap<UUID, UUID>();
        for (var identity : existing) {
            byId.put(identity.citizen(), identity.settlement());
        }
        var missing = new ArrayList<UUID>(INITIAL_CREW);
        for (int index = 0; index < INITIAL_CREW; index++) {
            var id = initialIdentity(settlement, index);
            var owner = byId.get(id);
            if (owner == null) {
                missing.add(id);
            } else if (!settlement.equals(owner)) {
                return err(CitizenPopulation.Admission.DUPLICATE);
            }
        }
        if (missing.size() > CAPACITY - existing.size()) {
            return err(CitizenPopulation.Admission.CAPACITY);
        }
        for (var id : missing) {
            var admission = admit(id, settlement);
            if (admission instanceof Err(var failure)) {
                return err(failure);
            }
        }
        // Initialize missing founder genomes after identity admission. Existing
        // genomes are authoritative and are never regenerated on retry.
        for (int index = 0; index < INITIAL_CREW; index++) {
            var id = initialIdentity(settlement, index);
            var reference = population.referenceFor(id).toOptional().orElseThrow();
            if (genomes.genome(reference).isNone()) {
                var next = revision.next().ok().toOptional().orElseThrow();
                var initialized = genomes.initialize(reference,
                        CitizenGenetics.founder(settlement.getMostSignificantBits() ^ settlement.getLeastSignificantBits(), id));
                if (initialized instanceof Err(var failure)) {
                    return err(new CitizenPopulation.AllocationRejected(
                            ((CitizenGenomeStorage.AllocationRejected) failure).cause()));
                }
                revision = next;
            }
        }
        for (int index = 0; index < INITIAL_CREW; index++) {
            var id = initialIdentity(settlement, index);
            var reference = population.referenceFor(id).toOptional().orElseThrow();
            if (lives.profile(reference).isNone()) {
                var next = revision.next().ok().toOptional().orElseThrow();
                var initialized = lives.initialize(reference, CitizenLifeProfile.founder(id, index, 0));
                if (initialized instanceof Err(var failure)) {
                    return err(new CitizenPopulation.AllocationRejected(
                            ((CitizenLifeStorage.AllocationRejected) failure).cause()));
                }
                revision = next;
            }
        }
        for (int index = 0; index < INITIAL_CREW; index++) {
            var reference = population.referenceFor(initialIdentity(settlement, index)).toOptional().orElseThrow();
            if (lineages.lineage(reference).isNone()) {
                var next = revision.next().ok().toOptional().orElseThrow();
                var initialized = lineages.initialize(reference, new CitizenLineage.Founder());
                if (initialized instanceof Err(var failure)) {
                    return err(new CitizenPopulation.AllocationRejected(
                            ((CitizenLineageStorage.AllocationRejected) failure).cause()));
                }
                revision = next;
            }
        }
        return ok(INITIAL_CREW);
    }

    public sealed interface BirthFailure permits BirthAdmission, BirthPlanning, BirthPopulation,
            BirthGenome, BirthLife, BirthLineage {}
    public enum BirthAdmission implements BirthFailure { UNKNOWN_PARENT, INCOMPLETE_PARENT, DUPLICATE_CHILD }
    public record BirthPlanning(CitizenBirthPlanner.Failure cause) implements BirthFailure {}
    public record BirthPopulation(CitizenPopulation.Failure cause) implements BirthFailure {}
    public record BirthGenome(CitizenGenomeStorage.Failure cause) implements BirthFailure {}
    public record BirthLife(CitizenLifeStorage.Failure cause) implements BirthFailure {}
    public record BirthLineage(CitizenLineageStorage.Failure cause) implements BirthFailure {}

    /** Trusted owner-thread action; resources and consent must be validated by the caller.
     * No partial child survives a typed rejection; checkpoint revision advances only on success. */
    public Result<CitizenBirthPlanner.Newborn, BirthFailure> birth(long seed, long day, UUID child,
            UUID mother, UUID father, boolean resourcesAvailable) {
        requireNonNull(child);
        requireNonNull(mother);
        requireNonNull(father);
        if (population.referenceFor(child).isSome()) return err(BirthAdmission.DUPLICATE_CHILD);
        var maternal = population.referenceFor(mother);
        var paternal = population.referenceFor(father);
        if (maternal.isNone() || paternal.isNone()) return err(BirthAdmission.UNKNOWN_PARENT);
        var first = birthParent(maternal.toOptional().orElseThrow());
        var second = birthParent(paternal.toOptional().orElseThrow());
        if (first.isNone() || second.isNone()) return err(BirthAdmission.INCOMPLETE_PARENT);
        return CitizenBirthPlanner.plan(seed, day, child, first.toOptional().orElseThrow(),
                second.toOptional().orElseThrow(), resourcesAvailable,
                id -> { var reference = population.referenceFor(id); return reference.isNone() ? none() : lineages.lineage(reference.toOptional().orElseThrow()); })
                .<BirthFailure>mapErr(BirthPlanning::new).andThen(this::commitBirth);
    }

    private Option<CitizenBirthPlanner.Parent> birthParent(EntityRef reference) {
        var identity = population.identity(reference).toOptional().orElseThrow();
        var life = lives.profile(reference);
        var genome = genomes.genome(reference);
        if (life.isNone() || genome.isNone()) return none();
        return some(new CitizenBirthPlanner.Parent(identity.citizen(), identity.settlement(),
                life.toOptional().orElseThrow(), genome.toOptional().orElseThrow()));
    }

    private Result<CitizenBirthPlanner.Newborn, BirthFailure> commitBirth(CitizenBirthPlanner.Newborn child) {
        var next = revision.next().ok().toOptional().orElseThrow();
        return population.admit(settlements.registry(), child.id(), child.settlement())
                .<BirthFailure>mapErr(BirthPopulation::new).andThen(reference -> {
                    boolean committed = false;
                    try {
                        var genome = genomes.initialize(reference, child.genome());
                        if (genome instanceof Err(var failure)) return err(new BirthGenome(failure));
                        var life = lives.initialize(reference, child.life());
                        if (life instanceof Err(var failure)) return err(new BirthLife(failure));
                        var lineage = lineages.initialize(reference, child.lineage());
                        if (lineage instanceof Err(var failure)) return err(new BirthLineage(failure));
                        revision = next;
                        committed = true;
                        return ok(child);
                    } finally {
                        if (!committed && !storage.destroyLocal(reference.handle())) {
                            throw new IllegalStateException("Cannot roll back incomplete newborn");
                        }
                    }
                });
    }

    /** Bounded cold founder-facing statistic; no per-tick scan. */
    public int countFor(UUID settlement) {
        requireNonNull(settlement);
        int count = 0;
        for (var identity : population.snapshot().ok().toOptional().orElseThrow()) {
            if (settlement.equals(identity.settlement())) {
                count++;
            }
        }
        return count;
    }

    /** One bounded population snapshot for a cold overview, not one ECS query per settlement. */
    public Map<UUID, Integer> populationBySettlement() {
        var counts = new HashMap<UUID, Integer>();
        for (var identity : population.snapshot().ok().toOptional().orElseThrow()) {
            counts.merge(identity.settlement(), 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    public record PopulationStatus(int placed, int waiting) {
        public static final PopulationStatus EMPTY = new PopulationStatus(0, 0);

        public int total() {
            return placed + waiting;
        }

        public PopulationStatus plus(PopulationStatus other) {
            return new PopulationStatus(placed + other.placed, waiting + other.waiting);
        }
    }

    /** Single detached ECS snapshot for logical placement statistics, independent of physical entity loading. */
    public Map<UUID, PopulationStatus> placementBySettlement() {
        var counts = new HashMap<UUID, PopulationStatus>();
        for (var state : positions.snapshot().ok().toOptional().orElseThrow()) {
            var status = state.position().isSome() ? new PopulationStatus(1, 0) : new PopulationStatus(0, 1);
            counts.merge(state.identity().settlement(), status, PopulationStatus::plus);
        }
        return Map.copyOf(counts);
    }

    public record PlacementReport(int placed, int remaining) {}

    /** At most one initial crew per invocation. Caller authenticates the anchor and terrain reader. */
    public PlacementReport placeUnassigned(UUID settlement, BlockPoint anchor, CitizenSpawnSearch.Reader reader) {
        requireNonNull(settlement);
        requireNonNull(anchor);
        requireNonNull(reader);
        var territory = settlements.registry().find(settlement).toOptional().orElseThrow();
        var occupied = new HashSet<BlockPoint>();
        var missing = new ArrayList<UUID>();
        for (var state : positions.snapshot().ok().toOptional().orElseThrow()) {
            if (settlement.equals(state.identity().settlement())) {
                state.position().match(point -> occupied.add(point), () -> missing.add(state.identity().citizen()));
            }
        }
        int placed = 0;
        for (var citizen : missing.stream().limit(INITIAL_CREW).toList()) {
            var candidate = CitizenSpawnSearch.find(territory.territory(), anchor, feet ->
                    occupied.contains(feet) ? CitizenSpawnSearch.Observation.BLOCKED : reader.read(feet));
            if (candidate.isErr()) {
                break;
            }
            var point = candidate.ok().toOptional().orElseThrow();
            var reference = population.referenceFor(citizen).toOptional().orElseThrow();
            if (place(reference, territory.dimension(), point).isErr()) {
                break;
            }
            occupied.add(point);
            placed++;
        }
        return new PlacementReport(placed, missing.size() - placed);
    }

    /** Detached positioned citizens, in persistent UUID order; no ECS handle escapes. */
    public List<CitizenPosition.State> positionedCitizens(UUID settlement) {
        requireNonNull(settlement);
        return positions.snapshot().ok().toOptional().orElseThrow().stream()
                .filter(state -> settlement.equals(state.identity().settlement()) && state.position().isSome()).toList();
    }

    public record ProjectionCandidate(SettlementRegistry.Settlement settlement, CitizenPosition.State state) {

        /** Position absence is authoritative: a native entity must not represent an unplaced row. */
        public boolean matchesLocation(NamespacedId dimension, BlockPoint point) {
            return settlement.dimension().equals(dimension) && state.position().isSomeAnd(point::equals);
        }
    }

    public record ProjectionTurn(int nextIndex, Option<ProjectionCandidate> candidate) {}

    /**
     * Cold global round-robin visit, one row even if it is unplaced. The UUID-sorted
     * snapshot is detached only for this call and never retained across ticks.
     * Changes to the population may shift a turn; the next full rotation retries.
     */
    public ProjectionTurn projectionTurn(int cursor) {
        var states = positions.snapshot().ok().toOptional().orElseThrow();
        if (states.isEmpty()) {
            return new ProjectionTurn(0, none());
        }
        int index = Math.floorMod(cursor, states.size());
        var state = states.get(index);
        var candidate = new ProjectionCandidate(
                settlements.registry().find(state.identity().settlement()).toOptional().orElseThrow(), state);
        return new ProjectionTurn((index + 1) % states.size(), some(candidate));
    }

    public Option<CitizenPopulation.Identity> identity(EntityRef reference) {
        return population.identity(reference);
    }

    /** Trusted logical placement; physical terrain safety is a separate adapter contract. */
    public Result<BlockPoint, CitizenPosition.Failure> place(EntityRef reference, NamespacedId dimension, BlockPoint point) {
        var next = revision.next().ok().toOptional().orElseThrow();
        return positions.place(settlements.registry(), reference, dimension, point).map(value -> {
            revision = next;
            return value;
        });
    }

    public enum StepFailure {
        UNKNOWN_CITIZEN, STALE_POSITION, INVALID_STEP, OUTSIDE_TERRITORY, OCCUPIED
    }

    /**
     * Trusted owner-thread logical movement of a positioned citizen by one horizontal
     * cardinal cell (with at most one block of elevation change). Expected position
     * prevents stale movement tasks from overwriting a newer location. The native
     * adapter must separately validate terrain, collision and authorization.
     */
    public Result<BlockPoint, StepFailure> step(UUID citizen, NamespacedId dimension,
            BlockPoint expected, BlockPoint destination) {
        requireNonNull(citizen);
        requireNonNull(dimension);
        requireNonNull(expected);
        requireNonNull(destination);
        var reference = population.referenceFor(citizen);
        if (reference.isNone()) {
            return err(StepFailure.UNKNOWN_CITIZEN);
        }
        var handle = reference.toOptional().orElseThrow();
        if (!positions.position(handle).isSomeAnd(expected::equals)) {
            return err(StepFailure.STALE_POSITION);
        }
        long horizontal = Math.abs((long) destination.x() - expected.x())
                + Math.abs((long) destination.z() - expected.z());
        long vertical = Math.abs((long) destination.y() - expected.y());
        if (horizontal != 1 || vertical > 1) {
            return err(StepFailure.INVALID_STEP);
        }
        var identity = population.identity(handle).toOptional().orElseThrow();
        var settlement = settlements.registry().find(identity.settlement()).toOptional().orElseThrow();
        if (!settlement.dimension().equals(dimension) || !settlement.territory().contains(destination)) {
            return err(StepFailure.OUTSIDE_TERRITORY);
        }
        for (var state : positions.snapshot().ok().toOptional().orElseThrow()) {
            if (state.identity().settlement().equals(identity.settlement())
                    && !state.identity().citizen().equals(citizen)
                    && state.position().isSomeAnd(destination::equals)) {
                return err(StepFailure.OCCUPIED);
            }
        }
        // The qualified row already has the position component (checked above).
        // On this owner thread there are no intervening callbacks or structural
        // changes, so place only overwrites existing primitive columns. A refusal
        // here would violate the validated ECS invariant, not be a normal outcome.
        return ok(place(handle, dimension, destination).ok().toOptional().orElseThrow());
    }

    /** Trusted server recovery: no identity is destroyed and only an actual removal dirties the archive. */
    public Result<Boolean, CitizenPosition.Failure> unplace(EntityRef reference) {
        var next = revision.next().ok().toOptional().orElseThrow();
        return positions.unplace(reference).map(changed -> {
            if (changed) {
                revision = next;
            }
            return changed;
        });
    }

    public Option<BlockPoint> position(EntityRef reference) {
        return positions.position(reference);
    }

    public int count() {
        return storage.size();
    }

    public boolean isDirty() {
        storage.size(); // Verify owner and lifetime even on a clean revision.
        return !revision.equals(savedRevision);
    }

    boolean belongsTo(WorldSettlementSession session) {
        return settlements == session;
    }

    /** Conservative existing reference-graph accounting policy, not measured object size. */
    public static long checkpointMemoryBytes() {
        return WorldZoneSession.checkpointMemoryBytes(CAPACITY);
    }

    Result<Option<Checkpoint>, MemoryError> prepareCheckpoint(MemoryBudget budget) {
        requireNonNull(budget);
        if (!isDirty()) {
            return ok(none());
        }
        int count = count();
        return budget.reserve(WorldZoneSession.checkpointMemoryBytes(count)).map(reservation -> {
            return some(Checkpoint.capture(path, reservation, revision,
                    () -> positions.snapshot().ok().toOptional().orElseThrow()));
        });
    }

    /** A stale completion cannot clear a later coordinate or population mutation. */
    void acknowledgeCheckpoint(Revision completed) {
        storage.size();
        if (revision.equals(completed)) {
            savedRevision = completed;
        }
    }

    static final class Checkpoint implements AutoCloseable {
        private final Path path;
        private final MemoryReservation reservation;
        private final Revision revision;
        private List<CitizenPosition.State> states;

        private Checkpoint(Path path, MemoryReservation reservation, Revision revision, List<CitizenPosition.State> states) {
            this.path = path;
            this.reservation = reservation;
            this.revision = revision;
            this.states = states;
        }

        static Checkpoint capture(Path path, MemoryReservation reservation, Revision revision,
                Supplier<List<CitizenPosition.State>> snapshot) {
            boolean retained = false;
            try {
                var result = new Checkpoint(path, reservation, revision, requireNonNull(snapshot.get()));
                retained = true;
                return result;
            } finally {
                if (!retained) {
                    reservation.close();
                }
            }
        }

        synchronized Revision write() throws IOException {
            if (states == null) {
                throw new IllegalStateException("Citizen checkpoint is closed");
            }
            CitizenArchiveFile.save(path, states);
            return revision;
        }

        @Override
        public synchronized void close() {
            states = null;
            reservation.close();
        }
    }

    @Override
    public void close() {
        storage.close();
    }
}
