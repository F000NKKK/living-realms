package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.file.Path;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveFile;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveSnapshot;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleProvenance;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

import static java.util.Objects.requireNonNull;

/** One world-owned capture and storage service. Never exposes a live owned sample. */
public final class SampleCaptureService implements AutoCloseable {

    public sealed interface Failure permits CaptureFailure, StoreFailure {}

    public record CaptureFailure(SampleCaptureGate.Failure cause) implements Failure {
        public CaptureFailure {
            requireNonNull(cause);
        }
    }

    public record StoreFailure(SampleRepository.StoreError cause) implements Failure {
        public StoreFailure {
            requireNonNull(cause);
        }
    }

    public sealed interface OpenFailure permits FileFailure, ProvenanceFailure {}

    public record FileFailure(KnowledgeArchiveFile.Failure cause) implements OpenFailure {
        public FileFailure {
            requireNonNull(cause);
        }
    }

    public record ProvenanceFailure(SampleProvenance.Failure cause) implements OpenFailure {
        public ProvenanceFailure {
            requireNonNull(cause);
        }
    }

    private final Thread owner = Thread.currentThread();
    private final SampleCaptureGate gate;
    private final SampleRepository repository;
    private boolean closed;
    private boolean capturing;
    /** Opaque identity of a successful publication; never carries archive payload. */
    static final class Generation {
        private Generation() {}
    }

    private Generation generation = new Generation();
    private Generation savedGeneration = generation;

    /** Immutable checkpoint identity and owned payload; transfer only to a file worker. */
    record Checkpoint(Generation generation, KnowledgeArchiveSnapshot snapshot) implements AutoCloseable {
        @Override
        public void close() {
            snapshot.close();
        }
    }

    public SampleCaptureService(MemoryBudget budget, int maxBlocksPerCapture, int maxBlocksPerTick,
            int maxPalette, int maxSamples) {
        this(new SampleCaptureGate(budget, maxBlocksPerCapture, maxBlocksPerTick, maxPalette),
                new SampleRepository(maxSamples));
    }

    private SampleCaptureService(SampleCaptureGate gate, SampleRepository repository) {
        this.gate = gate;
        this.repository = repository;
    }

    /**
     * Open persistent storage at the world lifecycle boundary. Historical and orphaned
     * evidence is retained but never grants live authorization; conflicts refuse startup.
     * Production limits follow the persisted format.
     */
    public static Result<SampleCaptureService, OpenFailure> open(Path path, WorldZoneSession zones,
            MemoryBudget budget, int maxBlocksPerTick) {
        requireNonNull(zones);
        var gate = new SampleCaptureGate(budget, SampleArchiveCodec.MAX_BLOCKS, maxBlocksPerTick,
                SampleArchiveCodec.MAX_PALETTE);
        return KnowledgeArchiveFile.load(path, budget).<OpenFailure>mapErr(FileFailure::new)
                .andThen(loaded -> {
                    var staged = loaded.unwrapOrElse(SampleRepository::persistent);
                    boolean retained = false;
                    try {
                        var validation = zones.inspectKnowledge(staged);
                        if (validation instanceof Err(var failure)) {
                            return err(new ProvenanceFailure(failure));
                        }
                        Result<SampleCaptureService, OpenFailure> result = ok(new SampleCaptureService(gate, staged));
                        retained = true;
                        return result;
                    } finally {
                        if (!retained) {
                            staged.close();
                        }
                    }
                });
    }

    /** Clean sessions perform no I/O. A failed save leaves the service dirty. */
    public Result<Unit, KnowledgeArchiveFile.Failure> save(Path path) {
        checkOpen();
        requireNonNull(path);
        if (!isDirty()) {
            return ok();
        }
        var result = KnowledgeArchiveFile.save(path, repository);
        if (result.isOk()) {
            savedGeneration = generation;
        }
        return result;
    }

    public boolean isDirty() {
        checkOpen();
        return generation != savedGeneration;
    }

    Result<Option<Checkpoint>, KnowledgeArchiveCodec.ArchiveError> prepareCheckpoint(MemoryBudget budget) {
        checkOpen();
        requireNonNull(budget);
        if (!isDirty()) {
            return ok(none());
        }
        return KnowledgeArchiveSnapshot.capture(repository, budget)
                .map(snapshot -> some(new Checkpoint(generation, snapshot)));
    }

    /** Only the successful write of this generation may clear dirty state. */
    void acknowledgeCheckpoint(Generation completedGeneration) {
        checkOpen();
        if (requireNonNull(completedGeneration) == generation) {
            savedGeneration = generation;
        }
    }

    public void nextTick() {
        checkOpen();
        gate.nextTick();
    }

    /** Successful publication retains the new evidence; refusal closes only the new sample. */
    public Result<SpatialZone, Failure> capture(PlayerZoneAccess access, RealmZoneTargets.Target expected,
            Predicate<SpatialZone> visible, BlockSample.Reader reader) {
        checkOpen();
        capturing = true;
        try {
            return gate.capture(access, expected, visible, reader)
                    .<Failure>mapErr(CaptureFailure::new).andThen(this::publish);
        } finally {
            capturing = false;
        }
    }

    private Result<SpatialZone, Failure> publish(BlockSample sample) {
        boolean retained = false;
        try {
            var stored = repository.store(sample);
            retained = stored.isOk();
            if (retained) {
                generation = new Generation();
            }
            return stored.<Failure>mapErr(StoreFailure::new);
        } finally {
            if (!retained) {
                sample.close();
            }
        }
    }

    @Override
    public void close() {
        checkIdle();
        if (closed) {
            return;
        }
        repository.close();
        closed = true;
    }

    private void checkOpen() {
        checkIdle();
        if (closed) {
            throw new IllegalStateException("Sample capture service is closed");
        }
    }

    private void checkIdle() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Sample capture service belongs to another thread");
        }
        if (capturing) {
            throw new IllegalStateException("Sample capture service cannot reenter");
        }
    }
}
