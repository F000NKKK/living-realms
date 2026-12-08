package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;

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

    public sealed interface Failure permits PreparationFailure, ZonePreparationFailure, ZoneFailure, KnowledgeFailure {}
    public record PreparationFailure(KnowledgeArchiveCodec.ArchiveError cause) implements Failure {}
    public record ZonePreparationFailure(MemoryError cause) implements Failure {}
    public record ZoneFailure(IOException cause) implements Failure {}
    public record KnowledgeFailure(KnowledgeArchiveFile.Failure cause) implements Failure {}

    private static final Result<Unit, Failure> IDLE = ok();

    private record Completion(Option<Revision> zones,
            Option<SampleCaptureService.Generation> knowledge, Result<Unit, Failure> outcome) {}

    private record Work(Option<WorldZoneSession.Checkpoint> zones,
            Option<SampleCaptureService.Checkpoint> knowledge, Path path) {

        Completion write() {
            try {
                Option<Revision> saved = none();
                if (zones instanceof Some<WorldZoneSession.Checkpoint>(var checkpoint)) {
                    try {
                        saved = some(checkpoint.write());
                    } catch (IOException failure) {
                        return new Completion(none(), none(), err(new ZoneFailure(failure)));
                    }
                }
                if (knowledge instanceof Some<SampleCaptureService.Checkpoint>(var checkpoint)) {
                    if (checkpoint.snapshot().write(path) instanceof Err<Unit, KnowledgeArchiveFile.Failure>(var failure)) {
                        return new Completion(saved, none(), err(new KnowledgeFailure(failure)));
                    }
                }
                return new Completion(saved, knowledge.map(SampleCaptureService.Checkpoint::generation), IDLE);
            } finally {
                release(zones, knowledge);
            }
        }
    }

    private static void release(Option<WorldZoneSession.Checkpoint> zones,
            Option<SampleCaptureService.Checkpoint> knowledge) {
        try {
            knowledge.inspect(SampleCaptureService.Checkpoint::close);
        } finally {
            zones.inspect(WorldZoneSession.Checkpoint::close);
        }
    }

    private final WorldZoneSession zones;
    private final SampleCaptureService knowledge;
    private final Path path;
    private final MemoryBudget budget;
    private final SingleFlight<Completion> flight = new SingleFlight<>();
    private boolean followUpRequested;

    public WorldCheckpoint(WorldZoneSession zones, SampleCaptureService knowledge, Path path, MemoryBudget budget) {
        this.zones = requireNonNull(zones);
        this.knowledge = requireNonNull(knowledge);
        this.path = requireNonNull(path);
        this.budget = requireNonNull(budget);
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
        boolean transferred = false;
        try {
            var prepared = knowledge.prepareCheckpoint(budget);
            if (prepared instanceof Err<Option<SampleCaptureService.Checkpoint>, KnowledgeArchiveCodec.ArchiveError>(var failure)) {
                return err(new PreparationFailure(failure));
            }
            sampleSnapshot = ((Ok<Option<SampleCaptureService.Checkpoint>, KnowledgeArchiveCodec.ArchiveError>) prepared).value();
            if (zoneSnapshot.isNone() && sampleSnapshot.isNone()) {
                return IDLE;
            }
            var work = new Work(zoneSnapshot, sampleSnapshot, path);
            // Owner-confined SingleFlight was empty above; no other admission can intervene.
            transferred = flight.submit(work::write);
            return IDLE;
        } finally {
            if (!transferred) {
                release(zoneSnapshot, sampleSnapshot);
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

    private Result<Unit, Failure> observe(Option<Completion> completed) {
        if (completed instanceof Some<Completion>(var result)) {
            result.zones().inspect(zones::acknowledgeCheckpoint);
            result.knowledge().inspect(knowledge::acknowledgeCheckpoint);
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
            throw new IOException("Cannot finish Living Realms checkpoint: " + failure);
        }
    }
}
