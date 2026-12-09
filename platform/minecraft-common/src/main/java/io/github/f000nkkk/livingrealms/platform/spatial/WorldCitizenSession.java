package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenArchiveFile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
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

/** First-slice, append-only logical population; owner confined, one bounded ECS store. */
public final class WorldCitizenSession implements AutoCloseable {

    public static final int CAPACITY = CitizenPopulation.MAX_ADMISSION_ROWS;
    public static final int ARENA_BYTES = 65536;
    public static final int INITIAL_CREW = 3;
    private static final String INITIAL_ID_PREFIX = "livingrealms:initial_citizen:v1:";

    private final Path path;
    private final WorldSettlementSession settlements;
    private final EcsStorage storage;
    private final CitizenPopulation population;
    private int savedCount;

    private WorldCitizenSession(Path path, WorldSettlementSession settlements, EcsStorage storage,
            ComponentTypeRegistry catalog) {
        this.path = path;
        this.settlements = settlements;
        this.storage = storage;
        population = new CitizenPopulation(storage, catalog);
        savedCount = storage.size();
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
        List<CitizenPopulation.Identity> identities;
        try {
            identities = CitizenArchiveFile.load(path);
        } catch (NoSuchFileException missing) {
            identities = List.of();
        }
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(CitizenPopulation.SCHEMA);
        var catalog = builder.build(Revision.INITIAL);
        var restored = CitizenArchiveFile.restore(identities, settlements.registry(), budget, backend,
                arenaBytes, CAPACITY, catalog);
        if (restored instanceof Err(var failure)) {
            throw new IOException("Cannot restore logical citizens: " + failure);
        }
        var store = restored.ok().toOptional().orElseThrow();
        return new WorldCitizenSession(path, settlements, store, catalog);
    }

    /** Trusted server action; this session is the only structural admission owner. */
    public Result<EntityRef, CitizenPopulation.Failure> admit(UUID citizen, UUID settlement) {
        return population.admit(settlements.registry(), citizen, settlement);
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
        return ok(INITIAL_CREW);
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

    public Option<CitizenPopulation.Identity> identity(EntityRef reference) {
        return population.identity(reference);
    }

    public int count() {
        return storage.size();
    }

    public boolean isDirty() {
        return count() != savedCount;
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
            return some(Checkpoint.capture(path, reservation,
                    () -> population.snapshot().ok().toOptional().orElseThrow()));
        });
    }

    /** Append-only count is a monotonic watermark; removal/edit will require revisions. */
    void acknowledgeCheckpoint(int count) {
        if (storage.size() == count) {
            savedCount = count;
        }
    }

    static final class Checkpoint implements AutoCloseable {
        private final Path path;
        private final MemoryReservation reservation;
        private List<CitizenPopulation.Identity> identities;

        private Checkpoint(Path path, MemoryReservation reservation, List<CitizenPopulation.Identity> identities) {
            this.path = path;
            this.reservation = reservation;
            this.identities = identities;
        }

        static Checkpoint capture(Path path, MemoryReservation reservation,
                Supplier<List<CitizenPopulation.Identity>> snapshot) {
            boolean retained = false;
            try {
                var result = new Checkpoint(path, reservation, requireNonNull(snapshot.get()));
                retained = true;
                return result;
            } finally {
                if (!retained) {
                    reservation.close();
                }
            }
        }

        synchronized int write() throws IOException {
            if (identities == null) {
                throw new IllegalStateException("Citizen checkpoint is closed");
            }
            CitizenArchiveFile.save(path, identities);
            return identities.size();
        }

        @Override
        public synchronized void close() {
            identities = null;
            reservation.close();
        }
    }

    @Override
    public void close() {
        storage.close();
    }
}
