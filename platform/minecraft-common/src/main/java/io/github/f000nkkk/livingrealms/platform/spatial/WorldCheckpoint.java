package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveFile;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Ok;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One world-owned checkpoint coordinator. Only immutable snapshots cross the worker boundary. */
public final class WorldCheckpoint {

    public sealed interface Failure permits PreparationFailure, ZoneFailure, KnowledgeFailure {}
    public record PreparationFailure(KnowledgeArchiveCodec.ArchiveError cause) implements Failure {}
    public record ZoneFailure(IOException cause) implements Failure {}
    public record KnowledgeFailure(KnowledgeArchiveFile.Failure cause) implements Failure {}

    private static final Result<Unit, Failure> IDLE = ok();

    private record Completion(Option<WorldZoneSession.Checkpoint> zones,
            Option<SampleCaptureService.Checkpoint> knowledge, Result<Unit, Failure> outcome) {}

    private record Work(Option<WorldZoneSession.Checkpoint> zones,
            Option<SampleCaptureService.Checkpoint> knowledge, Path path) {

        Completion write() {
            try {
                if (zones instanceof Some<WorldZoneSession.Checkpoint>(var checkpoint)) {
                    try {
                        ZoneArchiveFile.save(checkpoint.path(), checkpoint.archive());
                    } catch (IOException failure) {
                        return new Completion(none(), none(), err(new ZoneFailure(failure)));
                    }
                }
                if (knowledge instanceof Some<SampleCaptureService.Checkpoint>(var checkpoint)) {
                    if (checkpoint.snapshot().write(path) instanceof Err<Unit, KnowledgeArchiveFile.Failure>(var failure)) {
                        return new Completion(zones, none(), err(new KnowledgeFailure(failure)));
                    }
                }
                return new Completion(zones, knowledge, IDLE);
            } finally {
                knowledge.inspect(SampleCaptureService.Checkpoint::close);
            }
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
        var zoneSnapshot = zones.prepareCheckpoint();
        var prepared = knowledge.prepareCheckpoint(budget);
        if (prepared instanceof Err<Option<SampleCaptureService.Checkpoint>, KnowledgeArchiveCodec.ArchiveError>(var failure)) {
            return err(new PreparationFailure(failure));
        }
        var sampleSnapshot = ((Ok<Option<SampleCaptureService.Checkpoint>, KnowledgeArchiveCodec.ArchiveError>) prepared).value();
        if (zoneSnapshot.isNone() && sampleSnapshot.isNone()) {
            return IDLE;
        }
        var work = new Work(zoneSnapshot, sampleSnapshot, path);
        // Owner-confined SingleFlight was empty above; no other admission can intervene.
        flight.submit(work::write);
        return IDLE;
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

    /** Drain the old checkpoint first, then retry/save the latest dirty state synchronously. */
    public void finish() throws IOException {
        followUpRequested = false;
        awaitPending();
        zones.save(knowledge, path);
    }
}
