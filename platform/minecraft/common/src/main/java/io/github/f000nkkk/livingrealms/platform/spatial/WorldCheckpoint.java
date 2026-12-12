package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveFile;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Ok;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One world-owned checkpoint coordinator. Only immutable snapshots cross the worker boundary. */
public final class WorldCheckpoint {

    public sealed interface Failure permits PreparationFailure, ZonePreparationFailure, ZoneFailure, KnowledgeFailure, SettlementPreparationFailure, SettlementFailure,
            CitizenPreparationFailure, CitizenFailure, DirectoryFailure {}
    public record PreparationFailure(KnowledgeArchiveCodec.ArchiveError cause) implements Failure {}
    public record ZonePreparationFailure(MemoryError cause) implements Failure {}
    public record ZoneFailure(IOException cause) implements Failure {}
    public record KnowledgeFailure(KnowledgeArchiveFile.Failure cause) implements Failure {}
    public record SettlementPreparationFailure(MemoryError cause) implements Failure {}
    public record SettlementFailure(IOException cause) implements Failure {}
    public record CitizenPreparationFailure(MemoryError cause) implements Failure {}
    public record CitizenFailure(IOException cause) implements Failure {}
    public record DirectoryFailure(IOException cause, Result<Unit, Failure> preceding) implements Failure {}

    private static final Result<Unit, Failure> IDLE = ok();

    private record Completion(Option<Revision> zones,
            Option<SampleCaptureService.Generation> knowledge, Option<Revision> settlements, Option<Revision> citizens,
            boolean spatialCitizensWritten, Result<Unit, Failure> outcome) {}

    private record Work(Option<WorldZoneSession.Checkpoint> zones,
            Option<SampleCaptureService.Checkpoint> knowledge, Option<WorldZoneSession.Checkpoint> settlements,
            Option<WorldCitizenSession.Checkpoint> citizens, Option<WorldSpatialCitizenSession.Checkpoint> spatialCitizens,
            Path path, Option<DirectorySync> directorySync) {

        Completion write() {
            try {
                var result = writeArchives();
                if (directorySync instanceof Some<DirectorySync>(var sync)
                        && (result.zones().isSome() || result.knowledge().isSome()
                        || result.settlements().isSome() || result.citizens().isSome() || result.spatialCitizensWritten())) {
                    try {
                        // Explicit UNSUPPORTED preserves the existing atomic-file policy.
                        // A failed supported force does not acknowledge the published snapshots.
                        requireNonNull(sync.force(path.toAbsolutePath().normalize().getParent()));
                    } catch (IOException failure) {
                        return new Completion(none(), none(), none(), none(), false,
                                err(new DirectoryFailure(failure, result.outcome())));
                    }
                }
                return result;
            } finally {
                release(zones, knowledge, settlements, citizens);
            }
        }

        private Completion writeArchives() {
                Option<Revision> saved = none();
                if (zones instanceof Some<WorldZoneSession.Checkpoint>(var checkpoint)) {
                    try {
                        saved = some(checkpoint.write());
                    } catch (IOException failure) {
                        return new Completion(none(), none(), none(), none(), false, err(new ZoneFailure(failure)));
                    }
                }
                if (knowledge instanceof Some<SampleCaptureService.Checkpoint>(var checkpoint)) {
                    if (checkpoint.snapshot().write(path) instanceof Err<Unit, KnowledgeArchiveFile.Failure>(var failure)) {
                        return new Completion(saved, none(), none(), none(), false, err(new KnowledgeFailure(failure)));
                    }
                }
                var savedKnowledge = knowledge.map(SampleCaptureService.Checkpoint::generation);
                Option<Revision> savedSettlements = none();
                if (settlements instanceof Some<WorldZoneSession.Checkpoint>(var checkpoint)) {
                    try {
                        savedSettlements = some(checkpoint.write());
                    } catch (IOException failure) {
                        return new Completion(saved, savedKnowledge, none(), none(), false, err(new SettlementFailure(failure)));
                    }
                }
                Option<Revision> savedCitizens = none();
                if (citizens instanceof Some<WorldCitizenSession.Checkpoint>(var checkpoint)) {
                    try {
                        savedCitizens = some(checkpoint.write());
                    } catch (IOException failure) {
                        return new Completion(saved, savedKnowledge, savedSettlements, none(), false, err(new CitizenFailure(failure)));
                    }
                }
                if (spatialCitizens instanceof Some<WorldSpatialCitizenSession.Checkpoint>(var checkpoint)) {
                    try {
                        checkpoint.write();
                    } catch (IOException failure) {
                        return new Completion(saved, savedKnowledge, savedSettlements, savedCitizens, false,
                                err(new CitizenFailure(failure)));
                    }
                }
                return new Completion(saved, savedKnowledge, savedSettlements, savedCitizens,
                        spatialCitizens.isSome(), IDLE);
        }
    }

    private static void release(Option<WorldZoneSession.Checkpoint> zones,
            Option<SampleCaptureService.Checkpoint> knowledge, Option<WorldZoneSession.Checkpoint> settlements,
            Option<WorldCitizenSession.Checkpoint> citizens) {
        try {
            citizens.inspect(WorldCitizenSession.Checkpoint::close);
        } finally {
            try {
                settlements.inspect(WorldZoneSession.Checkpoint::close);
            } finally {
                try {
                    knowledge.inspect(SampleCaptureService.Checkpoint::close);
                } finally {
                    zones.inspect(WorldZoneSession.Checkpoint::close);
                }
            }
        }
    }

    private final WorldZoneSession zones;
    private final SampleCaptureService knowledge;
    private final Path path;
    private final Option<DirectorySync> directorySync;
    private final MemoryBudget budget;
    private final Option<WorldSettlementSession> settlements;
    private final Option<WorldCitizenSession> citizens;
    private final Option<WorldSpatialCitizenSession> spatialCitizens;
    private Option<WorldSpatialCitizenSession.Checkpoint> spatialInFlight = none();
    private final SingleFlight<Completion> flight = new SingleFlight<>();
    private boolean followUpRequested;

    public WorldCheckpoint(WorldZoneSession zones, SampleCaptureService knowledge, Path path, MemoryBudget budget) {
        this(zones, knowledge, path, budget, none());
    }

    public WorldCheckpoint(WorldZoneSession zones, SampleCaptureService knowledge, Path path, MemoryBudget budget,
            Option<WorldSettlementSession> settlements) {
        this(zones, knowledge, path, budget, settlements, none());
    }

    public WorldCheckpoint(WorldZoneSession zones, SampleCaptureService knowledge, Path path, MemoryBudget budget,
            Option<WorldSettlementSession> settlements, Option<WorldCitizenSession> citizens) {
        this(zones, knowledge, path, budget, settlements, citizens, none());
    }

    public WorldCheckpoint(WorldZoneSession zones, SampleCaptureService knowledge, Path path, MemoryBudget budget,
            Option<WorldSettlementSession> settlements, Option<WorldCitizenSession> citizens,
            Option<DirectorySync> directorySync) {
        this(zones, knowledge, path, budget, settlements, citizens, none(), directorySync);
    }

    /** Spatial ownership uses the same worker, ordering and durability policy as other world archives. */
    public static WorldCheckpoint forSpatial(WorldZoneSession zones, SampleCaptureService knowledge,
            Path path, MemoryBudget budget, WorldSettlementSession settlements,
            WorldSpatialCitizenSession citizens, Option<DirectorySync> directorySync) {
        return new WorldCheckpoint(zones, knowledge, path, budget, some(requireNonNull(settlements)),
                none(), some(requireNonNull(citizens)), directorySync);
    }

    private WorldCheckpoint(WorldZoneSession zones, SampleCaptureService knowledge, Path path, MemoryBudget budget,
            Option<WorldSettlementSession> settlements, Option<WorldCitizenSession> citizens,
            Option<WorldSpatialCitizenSession> spatialCitizens, Option<DirectorySync> directorySync) {
        this.zones = requireNonNull(zones);
        this.knowledge = requireNonNull(knowledge);
        this.settlements = requireNonNull(settlements);
        this.citizens = requireNonNull(citizens);
        this.spatialCitizens = requireNonNull(spatialCitizens);
        if (spatialCitizens.isSomeAnd(population -> !settlements.isSomeAnd(population::belongsTo))) {
            throw new IllegalArgumentException("Spatial citizen checkpoint requires its owning settlement session");
        }
        if (citizens.isSomeAnd(population -> !settlements.isSomeAnd(population::belongsTo))) {
            throw new IllegalArgumentException("Citizen checkpoint requires its owning settlement session");
        }
        this.path = requireNonNull(path);
        this.directorySync = requireNonNull(directorySync);
        this.budget = requireNonNull(budget);
        if (directorySync.isSome()) {
            var parent = path.toAbsolutePath().normalize().getParent();
            if (!parent.equals(zones.archiveDirectory())
                    || settlements.isSomeAnd(value -> !parent.equals(value.archiveDirectory()))
                    || citizens.isSomeAnd(value -> !parent.equals(value.archiveDirectory()))
                    || spatialCitizens.isSomeAnd(value -> !parent.equals(value.archiveDirectory()))) {
                throw new IllegalArgumentException("Host-synced checkpoint requires one archive directory");
            }
        }
    }

    /** Busy admission is a normal no-op. No queued snapshot accumulates. */
    public Result<Unit, Failure> request() {
        if (flight.isOccupied()) {
            return IDLE;
        }
        var zonePrepared = zones.prepareCheckpoint(budget);
        if (zonePrepared instanceof Err<Option<WorldZoneSession.Checkpoint>, MemoryError>(var failure)) {
            return err(new ZonePreparationFailure(failure));
        }
        var zoneSnapshot = ((Ok<Option<WorldZoneSession.Checkpoint>, MemoryError>) zonePrepared).value();
        Option<SampleCaptureService.Checkpoint> sampleSnapshot = none();
        Option<WorldZoneSession.Checkpoint> settlementSnapshot = none();
        Option<WorldCitizenSession.Checkpoint> citizenSnapshot = none();
        Option<WorldSpatialCitizenSession.Checkpoint> spatialSnapshot = none();
        boolean transferred = false;
        try {
            var prepared = knowledge.prepareCheckpoint(budget);
            if (prepared instanceof Err<Option<SampleCaptureService.Checkpoint>, KnowledgeArchiveCodec.ArchiveError>(var failure)) {
                return err(new PreparationFailure(failure));
            }
            sampleSnapshot = ((Ok<Option<SampleCaptureService.Checkpoint>, KnowledgeArchiveCodec.ArchiveError>) prepared).value();
            if (settlements instanceof Some<WorldSettlementSession>(var session)) {
                var settlementPrepared = session.prepareCheckpoint(budget);
                if (settlementPrepared instanceof Err<Option<WorldZoneSession.Checkpoint>, MemoryError>(var failure)) {
                    return err(new SettlementPreparationFailure(failure));
                }
                settlementSnapshot = settlementPrepared.ok().toOptional().orElseThrow();
            }
            if (citizens instanceof Some<WorldCitizenSession>(var session)) {
                var citizenPrepared = session.prepareCheckpoint(budget);
                if (citizenPrepared instanceof Err<Option<WorldCitizenSession.Checkpoint>, MemoryError>(var failure)) {
                    return err(new CitizenPreparationFailure(failure));
                }
                citizenSnapshot = citizenPrepared.ok().toOptional().orElseThrow();
            }
            if (spatialCitizens instanceof Some<WorldSpatialCitizenSession>(var session)) {
                try {
                    var preparedSpatial = session.prepareCheckpoint(budget);
                    if (preparedSpatial instanceof Err<Option<WorldSpatialCitizenSession.Checkpoint>, MemoryError>(var failure)) {
                        return err(new CitizenPreparationFailure(failure));
                    }
                    spatialSnapshot = preparedSpatial.ok().toOptional().orElseThrow();
                } catch (IOException failure) {
                    return err(new CitizenFailure(failure));
                }
            }
            if (zoneSnapshot.isNone() && sampleSnapshot.isNone() && settlementSnapshot.isNone()
                    && citizenSnapshot.isNone() && spatialSnapshot.isNone()) {
                return IDLE;
            }
            var work = new Work(zoneSnapshot, sampleSnapshot, settlementSnapshot, citizenSnapshot,
                    spatialSnapshot, path, directorySync);
            // Owner-confined SingleFlight was empty above; no other admission can intervene.
            transferred = flight.submit(work::write);
            if (transferred) spatialInFlight = spatialSnapshot;
            return IDLE;
        } finally {
            if (!transferred) {
                try {
                    finishSpatial(spatialSnapshot, false);
                } finally {
                    release(zoneSnapshot, sampleSnapshot, settlementSnapshot, citizenSnapshot);
                }
            }
        }
    }

    /**
     * Explicit world save signal. A busy worker retains just one follow-up flag,
     * not another snapshot. The owner captures the latest revision after completion.
     */
    public Result<Unit, Failure> requestLatest() {
        if (flight.isOccupied()) {
            followUpRequested = true;
            return IDLE;
        }
        return request();
    }

    public Result<Unit, Failure> poll() {
        return observe(flight.poll());
    }

    Result<Unit, Failure> awaitPending() {
        return observe(flight.await());
    }

    private void finishSpatial(Option<WorldSpatialCitizenSession.Checkpoint> ticket, boolean durable) {
        ticket.inspect(value -> spatialCitizens.toOptional().orElseThrow().finishCheckpoint(value, durable));
    }

    private Result<Unit, Failure> observe(Option<Completion> completed) {
        if (completed instanceof Some<Completion>(var result)) {
            finishSpatial(spatialInFlight, result.spatialCitizensWritten());
            spatialInFlight = none();
            result.zones().inspect(zones::acknowledgeCheckpoint);
            result.knowledge().inspect(knowledge::acknowledgeCheckpoint);
            settlements.inspect(session -> result.settlements().inspect(session::acknowledgeCheckpoint));
            citizens.inspect(session -> result.citizens().inspect(session::acknowledgeCheckpoint));
            boolean followUp = followUpRequested;
            followUpRequested = false;
            // Do not create a tight retry loop on storage failure. The next explicit
            // save or periodic checkpoint can retry the still-dirty authoritative data.
            if (followUp && result.outcome().isOk()) {
                return request();
            }
            return result.outcome();
        }
        return IDLE;
    }

    /**
     * Shutdown alone may wait. Drain older work, then make one final attempt at the
     * latest dirty state through the same bounded admission and worker as normal saves.
     * An earlier recoverable failure may be retried; a final failure is never hidden.
     */
    public void finish() throws IOException {
        followUpRequested = false;
        awaitPending();
        requireSaved(request());
        requireSaved(awaitPending());
    }

    private static void requireSaved(Result<Unit, Failure> outcome) throws IOException {
        if (outcome instanceof Err<Unit, Failure>(var failure)) {
            if (failure instanceof ZoneFailure(var cause)) {
                throw cause;
            }
            if (failure instanceof SettlementFailure(var cause)) {
                throw cause;
            }
            if (failure instanceof CitizenFailure(var cause)) {
                throw cause;
            }
            throw new IOException("Cannot finish Living Realms checkpoint: " + failure);
        }
    }
}
