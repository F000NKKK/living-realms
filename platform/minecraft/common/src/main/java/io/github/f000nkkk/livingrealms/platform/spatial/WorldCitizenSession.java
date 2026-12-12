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
import io.github.f000nkkk.livingrealms.core.settlement.CitizenIdentityIndex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFamilySnapshot;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenomeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineageStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthPlanner;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthQueue;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthEvent;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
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
    public static final int BIRTH_CAPACITY = CitizenBirthQueue.MAX_PENDING;
    private static final int ECS_BYTES = 65536;
    public static final int ARENA_BYTES = ECS_BYTES + CitizenBirthQueue.memoryBytes(BIRTH_CAPACITY)
            + CitizenIdentityIndex.MEMORY_BYTES;
    public static final int INITIAL_CREW = CitizenLifeProfile.FOUNDER_COUNT;
    private static final String INITIAL_ID_PREFIX = "livingrealms:initial_citizen:v1:";

    private final Path path;

    Path archiveDirectory() { return path.toAbsolutePath().normalize().getParent(); }
    private final WorldSettlementSession settlements;
    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final CitizenIdentityIndex identities;
    private final CitizenPosition positions;
    private final CitizenGenomeStorage genomes;
    private final CitizenLifeStorage lives;
    private final CitizenLineageStorage lineages;
    private final MemoryScope birthScope;
    private final CitizenBirthQueue births;
    private long day;
    private Revision revision = Revision.INITIAL;
    private Revision savedRevision = Revision.INITIAL;

    private WorldCitizenSession(Path path, WorldSettlementSession settlements, EcsStorage storage,
            ComponentTypeRegistry catalog, MemoryScope birthScope, CitizenBirthQueue births,
            CitizenIdentityIndex identities, long day) {
        this.birthScope = birthScope;
        this.births = births;
        this.day = day;
        this.path = path;
        this.settlements = settlements;
        this.storage = storage;
        population = new CitizenPopulation(storage, catalog);
        this.identities = identities;
        population.referenceIndex().ok().toOptional().orElseThrow().forEach(this::publishIdentity);
        positions = new CitizenPosition(storage, catalog);
        genomes = new CitizenGenomeStorage(storage, catalog);
        lives = new CitizenLifeStorage(storage, catalog);
        lineages = new CitizenLineageStorage(storage, catalog);
    }

    /** Only absent files initialize empty; corrupt or orphaned records fail startup. */
    public static WorldCitizenSession open(Path path, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend) throws IOException {
        return open(path, settlements, budget, backend, ECS_BYTES);
    }

    /** Explicit arena limit for constrained hosts and allocation-failure regression tests. */
    static WorldCitizenSession open(Path path, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend, int arenaBytes) throws IOException {
        requireNonNull(path);
        requireNonNull(settlements);
        CitizenArchiveFile.Snapshot snapshot;
        try {
            snapshot = CitizenArchiveFile.loadSnapshot(path);
        } catch (NoSuchFileException missing) {
            snapshot = new CitizenArchiveFile.Snapshot(List.of(), List.of(), 0);
        }
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(CitizenPopulation.SCHEMA);
        builder.register(CitizenPosition.SCHEMA);
        builder.register(CitizenGenomeStorage.SCHEMA);
        builder.register(CitizenLifeStorage.SCHEMA);
        builder.register(CitizenLineageStorage.SCHEMA);
        var catalog = builder.build(Revision.INITIAL);
        var restored = CitizenArchiveFile.restore(snapshot.citizens(), settlements.registry(), budget, backend,
                arenaBytes, CAPACITY, catalog);
        if (restored instanceof Err(var failure)) {
            throw new IOException("Cannot restore logical citizens: " + failure);
        }
        var store = restored.ok().toOptional().orElseThrow();
        var scope = new MemoryScope(budget, backend);
        boolean retained = false;
        try {
            var arena = scope.allocateArena(CitizenBirthQueue.memoryBytes(BIRTH_CAPACITY));
            if (arena.isErr()) throw new IOException("Cannot allocate birth queue");
            var queue = CitizenBirthQueue.allocate(arena.ok().toOptional().orElseThrow(), BIRTH_CAPACITY)
                    .ok().toOptional().orElseThrow();
            for (var event : snapshot.births()) {
                // Archive validation already proves uniqueness and partition capacity.
                queue.schedule(event).ok().toOptional().orElseThrow();
            }
            var identityArena = scope.allocateArena(CitizenIdentityIndex.MEMORY_BYTES);
            if (identityArena.isErr()) throw new IOException("Cannot allocate citizen identity index");
            var identities = CitizenIdentityIndex.allocate(identityArena.ok().toOptional().orElseThrow())
                    .ok().toOptional().orElseThrow();
            var session = new WorldCitizenSession(path, settlements, store, catalog, scope, queue, identities, snapshot.day());
            retained = true;
            return session;
        } finally {
            if (!retained) {
                try { scope.close(); } finally { store.close(); }
            }
        }
    }

    private void publishIdentity(UUID citizen, EntityRef reference) {
        identities.publish(citizen, reference.handle());
    }

    private Option<EntityRef> referenceFor(UUID citizen) {
        return storage.referenceLocal(identities.handle(citizen));
    }

    /** Trusted server action; this session is the only structural admission owner. */
    public Result<EntityRef, CitizenPopulation.Failure> admit(UUID citizen, UUID settlement) {
        requireNonNull(citizen);
        requireNonNull(settlement);
        if (births.containsId(citizen)) return err(CitizenPopulation.Admission.DUPLICATE);
        if (availableAdmissionSlots() == 0) return err(CitizenPopulation.Admission.CAPACITY);
        var next = revision.next().ok().toOptional().orElseThrow();
        return population.admit(settlements.registry(), citizen, settlement).map(reference -> {
            publishIdentity(citizen, reference);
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
        if (missing.size() > availableAdmissionSlots()) {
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
            var reference = referenceFor(id).toOptional().orElseThrow();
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
            var reference = referenceFor(id).toOptional().orElseThrow();
            if (lives.profile(reference).isNone()) {
                var next = revision.next().ok().toOptional().orElseThrow();
                var initialized = lives.initialize(reference, CitizenLifeProfile.founder(id, index, day));
                if (initialized instanceof Err(var failure)) {
                    return err(new CitizenPopulation.AllocationRejected(
                            ((CitizenLifeStorage.AllocationRejected) failure).cause()));
                }
                revision = next;
            }
        }
        for (int index = 0; index < INITIAL_CREW; index++) {
            var reference = referenceFor(initialIdentity(settlement, index)).toOptional().orElseThrow();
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
        if (births.containsId(child)) return err(BirthAdmission.DUPLICATE_CHILD);
        return planBirth(seed, day, child, mother, father, resourcesAvailable).andThen(newborn ->
                availableAdmissionSlots() == 0
                        ? err(new BirthPopulation(CitizenPopulation.Admission.CAPACITY))
                        : commitBirth(newborn));
    }

    private Result<CitizenBirthPlanner.Newborn, BirthFailure> planBirth(long seed, long day, UUID child,
            UUID mother, UUID father, boolean resourcesAvailable) {
        requireNonNull(child);
        requireNonNull(mother);
        requireNonNull(father);
        if (referenceFor(child).isSome()) return err(BirthAdmission.DUPLICATE_CHILD);
        var maternal = referenceFor(mother);
        var paternal = referenceFor(father);
        if (maternal.isNone() || paternal.isNone()) return err(BirthAdmission.UNKNOWN_PARENT);
        var first = birthParent(maternal.toOptional().orElseThrow());
        var second = birthParent(paternal.toOptional().orElseThrow());
        if (first.isNone() || second.isNone()) return err(BirthAdmission.INCOMPLETE_PARENT);
        return CitizenBirthPlanner.plan(seed, day, child, first.toOptional().orElseThrow(),
                second.toOptional().orElseThrow(), resourcesAvailable,
                id -> referenceFor(id).andThen(lineages::lineage))
                .<BirthFailure>mapErr(BirthPlanning::new);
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
                        publishIdentity(child.id(), reference);
                        revision = next;
                        committed = true;
                        return ok(child);
                    } finally {
                        if (!committed) {
                            // Destruction is idempotent: the rollback postcondition is an absent row.
                            storage.destroyLocal(reference.handle());
                        }
                    }
                });
    }

    private long pairingCursor;

    /** A derived household index: successful conceptions and surviving lineage
     * are authoritative, so no additional archive or mutable pair table is needed.
     * Conflicting historical links fail closed rather than choosing an arbitrary partner.
     */
    private static final class HouseholdIndex {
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
            return !conflicts.contains(first) && !conflicts.contains(second)
                    && partners.getOrDefault(first, second).equals(second)
                    && partners.getOrDefault(second, first).equals(first);
        }
    }

    private HouseholdIndex householdIndex(List<CitizenPosition.State> states, List<CitizenBirthEvent> pending) {
        var index = new HouseholdIndex();
        for (var event : pending) index.link(event.mother(), event.father());
        for (var state : states) {
            if (state.lineage().toOptional().orElse(null) instanceof CitizenLineage.Parents parents) {
                index.link(parents.mother(), parents.father());
            }
        }
        return index;
    }

    /** Existing couples remain exclusive across checkpoint reloads. */
    public boolean householdAllows(UUID first, UUID second) {
        requireNonNull(first);
        requireNonNull(second);
        if (first.equals(second)) return false;
        return householdIndex(positions.snapshot().ok().toOptional().orElseThrow(), births.snapshot())
                .allows(first, second);
    }

    public static final long BIRTH_COOLDOWN_DAYS = 365;
    public record PairingReport(int inspected, int scheduled) {}

    /** Bounded candidate-pair rotation. Household eligibility is an external policy;
     * existing children enforce maternal cooldown even after checkpoint reload. */
    public PairingReport planFamilies(long seed, int budget,
            java.util.function.BiPredicate<UUID, UUID> householdEligible,
            java.util.function.Predicate<UUID> resourcesAvailable) {
        requireNonNull(householdEligible);
        requireNonNull(resourcesAvailable);
        if (budget < 0) throw new IllegalArgumentException("Negative pairing budget");
        storage.size();
        if (budget == 0) return new PairingReport(0, 0);
        var states = positions.snapshot().ok().toOptional().orElseThrow();
        var mothers = new ArrayList<CitizenPosition.State>();
        var fathers = new ArrayList<CitizenPosition.State>();
        var lastBirth = new HashMap<UUID, Long>();
        var busy = new HashSet<UUID>();
        var pending = births.snapshot();
        var households = householdIndex(states, pending);
        for (var event : pending) busy.add(event.mother());
        for (var state : states) {
            if (state.life().isNone()) continue;
            var life = state.life().toOptional().orElseThrow();
            if (state.lineage().toOptional().orElse(null) instanceof CitizenLineage.Parents parents) {
                lastBirth.merge(parents.mother(), life.birthDay(), Math::max);
            }
            if (life.birthDay() > day || life.stage(day) != CitizenLifeProfile.Stage.ADULT
                    || state.genome().isNone() || state.lineage().isNone()) continue;
            if (life.sex() == CitizenLifeProfile.Sex.FEMALE) mothers.add(state);
            else fathers.add(state);
        }
        long pairs = (long) mothers.size() * fathers.size();
        if (pairs == 0) return new PairingReport(0, 0);
        int inspected = 0;
        int scheduled = 0;
        while (inspected < Math.min(pairs, budget) && availableAdmissionSlots() > 0) {
            long index = Math.floorMod(pairingCursor, pairs);
            pairingCursor = (index + 1) % pairs;
            inspected++;
            var mother = mothers.get((int) (index / fathers.size()));
            var father = fathers.get((int) (index % fathers.size()));
            UUID maternal = mother.identity().citizen();
            UUID paternal = father.identity().citizen();
            UUID settlement = mother.identity().settlement();
            if (!settlement.equals(father.identity().settlement()) || busy.contains(maternal)) continue;
            Long previous = lastBirth.get(maternal);
            if (previous != null && day - previous < BIRTH_COOLDOWN_DAYS) continue;
            if (!households.allows(maternal, paternal) || !householdEligible.test(maternal, paternal)
                    || !resourcesAvailable.test(settlement)) continue;
            if (scheduleBirth(seed, maternal, paternal, true).isOk()) {
                busy.add(maternal);
                households.link(maternal, paternal);
                scheduled++;
            }
        }
        return new PairingReport(inspected, scheduled);
    }

    /** Verified supply is provided by an external settlement inventory adapter. */
    public record ResourceObservation(boolean verified, long foodUnits, int beds) {
        public ResourceObservation {
            if (foodUnits < 0 || beds < 0) throw new IllegalArgumentException("Negative supply");
        }
    }

    public record DemographyReport(CitizenBirthQueue.Report births, PairingReport pairs) {}

    public DemographyReport simulateDay(long seed, long targetDay, int eventBudget, int pairBudget,
            java.util.function.Function<UUID, ResourceObservation> observations,
            java.util.function.BiPredicate<UUID, UUID> householdEligible) {
        requireNonNull(observations);
        requireNonNull(householdEligible);
        if (pairBudget < 0 || eventBudget < 0 || targetDay < day) {
            throw new IllegalArgumentException("Invalid demographic cycle");
        }
        var observed = new HashMap<UUID, ResourceObservation>();
        var residentCounts = new HashMap<>(populationBySettlement());
        java.util.function.Function<UUID, CitizenResourcePolicy.Supply> supply =
                settlement -> {
                    var resource = observed.computeIfAbsent(settlement, id -> requireNonNull(observations.apply(id)));
                    int pending = 0;
                    for (var event : births.snapshot()) {
                        if (event.settlement().equals(settlement)) pending++;
                    }
                    return new CitizenResourcePolicy.Supply(
                            resource.verified(), resource.foodUnits(), resource.beds(), residentCounts.getOrDefault(settlement, 0), pending);
                };
        var deliveries = advanceDemography(seed, targetDay, eventBudget, settlement -> {
            residentCounts.put(settlement, countFor(settlement));
            return CitizenResourcePolicy.delivery(supply.apply(settlement))
                    == CitizenResourcePolicy.Decision.AVAILABLE;
        });
        if (deliveries.completed() > 0) {
            residentCounts.clear();
            residentCounts.putAll(populationBySettlement());
        }
        var pairs = planFamilies(seed, pairBudget, householdEligible, settlement ->
                CitizenResourcePolicy.conception(supply.apply(settlement))
                        == CitizenResourcePolicy.Decision.AVAILABLE);
        return new DemographyReport(deliveries, pairs);
    }

    /** Read-only projection data. Incomplete profiles are never fabricated. */
    public Option<CitizenAppearance> appearance(UUID citizen) {
        requireNonNull(citizen);
        var reference = referenceFor(citizen);
        if (reference.isNone()) return none();
        var entity = reference.toOptional().orElseThrow();
        var genome = genomes.genome(entity);
        var life = lives.profile(entity);
        if (genome.isNone() || life.isNone()) return none();
        var profile = life.toOptional().orElseThrow();
        if (profile.birthDay() > day) return none();
        return some(CitizenAppearance.derive(genome.toOptional().orElseThrow(), profile, day));
    }

    public long day() { storage.size(); return day; }

    public List<CitizenBirthEvent> pendingBirths() { return births.snapshot(); }

    public sealed interface ScheduleFailure permits SchedulePlanning, ScheduleQueue {}
    public record SchedulePlanning(BirthFailure cause) implements ScheduleFailure {}
    public record ScheduleQueue(CitizenBirthQueue.Rejection cause) implements ScheduleFailure {}

    /** Caller supplies the authoritative household and resource decision. */
    public Result<CitizenBirthEvent, ScheduleFailure> scheduleBirth(long seed, UUID mother, UUID father,
            boolean resourcesAvailable) {
        var maternal = referenceFor(mother);
        if (maternal.isNone()) return err(new SchedulePlanning(BirthAdmission.UNKNOWN_PARENT));
        var identity = population.identity(maternal.toOptional().orElseThrow()).toOptional().orElseThrow();
        if (mother.equals(father)) return err(new SchedulePlanning(new BirthPlanning(CitizenBirthPlanner.Failure.SAME_PARENT)));
        var event = CitizenBirthEvent.schedule(identity.settlement(), mother, father, day);
        var planned = planBirth(seed, day, event.id(), mother, father, resourcesAvailable);
        if (planned instanceof Err(var failure)) return err(new SchedulePlanning(failure));
        if (availableAdmissionSlots() == 0) return err(new ScheduleQueue(CitizenBirthQueue.Rejection.CAPACITY));
        return births.schedule(event).<ScheduleFailure>mapErr(ScheduleQueue::new).map(value -> {
            revision = revision.next().ok().toOptional().orElseThrow();
            return value;
        });
    }

    /** Monotonic calendar; at most budget pending events are inspected. */
    public CitizenBirthQueue.Report advanceDemography(long seed, long targetDay, int budget,
            java.util.function.Predicate<UUID> resourcesAvailable) {
        requireNonNull(resourcesAvailable);
        storage.size();
        if (targetDay < day || budget < 0) throw new IllegalArgumentException("Invalid demographic advance");
        if (targetDay != day) {
            day = targetDay;
            revision = revision.next().ok().toOptional().orElseThrow();
        }
        var report = births.process(day, budget, event -> {
            var outcome = planBirth(seed, day, event.id(), event.mother(), event.father(),
                    resourcesAvailable.test(event.settlement())).andThen(this::commitBirth);
            if (outcome.isOk()) return CitizenBirthQueue.Outcome.COMPLETED;
            var failure = outcome.err().toOptional().orElseThrow();
            if (failure instanceof BirthPlanning(var reason)) {
                return reason == CitizenBirthPlanner.Failure.INSUFFICIENT_RESOURCES
                        ? CitizenBirthQueue.Outcome.RETRY : CitizenBirthQueue.Outcome.CANCELLED;
            }
            if (failure instanceof BirthAdmission) return CitizenBirthQueue.Outcome.CANCELLED;
            return CitizenBirthQueue.Outcome.RETRY;
        });
        if (report.completed() > 0 || report.cancelled() > 0) revision = revision.next().ok().toOptional().orElseThrow();
        return report;
    }

    /** Bounded cold founder-facing statistic; no per-tick scan. */
    public int countFor(UUID settlement) {
        requireNonNull(settlement);
        return populationBySettlement().getOrDefault(settlement, 0);
    }

    /** One bounded population snapshot for a cold overview, not one ECS query per settlement. */
    public Map<UUID, Integer> populationBySettlement() {
        return population.countBySettlement().ok().toOptional().orElseThrow();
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

    /** Direct ECS aggregation, independent of physical entity loading. */
    public Map<UUID, PopulationStatus> placementBySettlement() {
        var counts = new HashMap<UUID, PopulationStatus>();
        positions.placementCounts().ok().toOptional().orElseThrow().forEach((settlement, status) ->
                counts.put(settlement, new PopulationStatus(status.placed(), status.waiting())));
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
        if (missing.isEmpty()) return new PlacementReport(0, 0);
        var surveyed = CitizenSpawnSearch.surveyFounding(territory.territory(), anchor,
                Math.min(missing.size(), INITIAL_CREW),
                feet -> occupied.contains(feet) ? CitizenSpawnSearch.Observation.BLOCKED : reader.read(feet));
        if (surveyed.isErr()) return new PlacementReport(0, missing.size());
        var candidates = surveyed.ok().toOptional().orElseThrow().candidates();
        int placed = 0;
        for (var point : candidates) {
            var reference = referenceFor(missing.get(placed)).toOptional().orElseThrow();
            if (place(reference, territory.dimension(), point).isErr()) break;
            placed++;
        }
        return new PlacementReport(placed, missing.size() - placed);
    }

    /** On-demand detached family snapshot; the platform checks viewer ownership. */
    public Option<CitizenFamilySnapshot> family(UUID settlement, UUID citizen) {
        requireNonNull(settlement);
        requireNonNull(citizen);
        return positions.snapshot().ok().andThen(rows -> CitizenFamilySnapshot.inspect(settlement, citizen, rows));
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
        return placeRest(reference, dimension, new CitizenPosition.Rest(point, 0)).map(CitizenPosition.Rest::point);
    }

    public Result<CitizenPosition.Rest, CitizenPosition.Failure> placeRest(EntityRef reference, NamespacedId dimension,
            CitizenPosition.Rest rest) {
        var next = revision.next().ok().toOptional().orElseThrow();
        return positions.placeRest(settlements.registry(), reference, dimension, rest).map(value -> {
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
        return commitStep(citizen, dimension, new CitizenPosition.Rest(expected, 0),
                new CitizenPosition.Rest(destination, 0), RestChange.BLOCK_STEP).map(CitizenPosition.Rest::point);
    }

    public Result<CitizenPosition.Rest, StepFailure> stepRest(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination) {
        return commitStep(citizen, dimension, expected, destination, RestChange.TERRAIN_STEP);
    }

    /** Trusted native scaffold transfer; ordinary walking and recovery remain separate. */
    public Result<CitizenPosition.Rest, StepFailure> climbScaffold(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination) {
        return commitStep(citizen, dimension, expected, destination, RestChange.SCAFFOLD);
    }

    /** Trusted correction after the native adapter confirms that a saved support changed. */
    public Result<CitizenPosition.Rest, StepFailure> recoverRest(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination) {
        return commitStep(citizen, dimension, expected, destination, RestChange.RECOVERY);
    }

    private enum RestChange { BLOCK_STEP, TERRAIN_STEP, SCAFFOLD, RECOVERY }

    private Result<CitizenPosition.Rest, StepFailure> commitStep(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest expected, CitizenPosition.Rest destination, RestChange change) {
        requireNonNull(citizen);
        requireNonNull(dimension);
        requireNonNull(expected);
        requireNonNull(destination);
        var reference = referenceFor(citizen);
        if (reference.isNone()) {
            return err(StepFailure.UNKNOWN_CITIZEN);
        }
        var handle = reference.toOptional().orElseThrow();
        if (!positions.rest(handle).isSomeAnd(expected::equals)) {
            return err(StepFailure.STALE_POSITION);
        }
        var from = expected.point();
        var to = destination.point();
        long horizontal = Math.abs((long) to.x() - from.x()) + Math.abs((long) to.z() - from.z());
        double rise = Math.abs(destination.feet().y() - expected.feet().y());
        boolean allowed = switch (change) {
            case BLOCK_STEP -> horizontal == 1 && rise <= 1;
            case TERRAIN_STEP -> horizontal == 1 && rise <= .5;
            case SCAFFOLD -> io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion
                    .onScaffold(expected, destination).isOk();
            case RECOVERY -> !destination.equals(expected) && CitizenSpawnSearch.withinRecovery(from, to);
        };
        if (!allowed) return err(StepFailure.INVALID_STEP);
        var identity = population.identity(handle).toOptional().orElseThrow();
        var settlement = settlements.registry().find(identity.settlement()).toOptional().orElseThrow();
        if (!settlement.dimension().equals(dimension) || !settlement.territory().contains(to)) {
            return err(StepFailure.OUTSIDE_TERRITORY);
        }
        for (var state : positions.snapshot().ok().toOptional().orElseThrow()) {
            if (state.identity().settlement().equals(identity.settlement())
                    && !state.identity().citizen().equals(citizen)
                    && state.position().isSomeAnd(to::equals)) {
                return err(StepFailure.OCCUPIED);
            }
        }
        // The qualified row already has the position component (checked above).
        // On this owner thread there are no intervening callbacks or structural
        // changes, so place only overwrites existing primitive columns. A refusal
        // here would violate the validated ECS invariant, not be a normal outcome.
        return ok(placeRest(handle, dimension, destination).ok().toOptional().orElseThrow());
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

    /** Pending deliveries reserve logical admission capacity before external recruitment. */
    public int availableAdmissionSlots() {
        return Math.max(0, CAPACITY - count() - births.size());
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
        return WorldZoneSession.checkpointMemoryBytes(CAPACITY + BIRTH_CAPACITY);
    }

    Result<Option<Checkpoint>, MemoryError> prepareCheckpoint(MemoryBudget budget) {
        requireNonNull(budget);
        if (!isDirty()) {
            return ok(none());
        }
        int count = count();
        return budget.reserve(WorldZoneSession.checkpointMemoryBytes(count + births.size())).map(reservation -> {
            return some(Checkpoint.capture(path, reservation, revision,
                    () -> new CitizenArchiveFile.Snapshot(positions.snapshot().ok().toOptional().orElseThrow(), births.snapshot(), day)));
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
        private CitizenArchiveFile.Snapshot states;

        private Checkpoint(Path path, MemoryReservation reservation, Revision revision, CitizenArchiveFile.Snapshot states) {
            this.path = path;
            this.reservation = reservation;
            this.revision = revision;
            this.states = states;
        }

        static Checkpoint capture(Path path, MemoryReservation reservation, Revision revision,
                Supplier<CitizenArchiveFile.Snapshot> snapshot) {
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
            CitizenArchiveFile.saveSnapshot(path, states);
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
        try { birthScope.close(); } finally { storage.close(); }
    }
}
