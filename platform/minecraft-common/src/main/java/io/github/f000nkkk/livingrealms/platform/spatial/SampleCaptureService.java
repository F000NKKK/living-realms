package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.BiFunction;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.RepeatingSampleProfile;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveFile;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveSnapshot;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleProvenance;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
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

    public sealed interface PreviewFailure permits PreviewAdmission, ProfileRejected, PlanRejected, PreviewMemory, InspectionRejected {}

    public enum PreviewAdmission implements PreviewFailure {
        WORLD_UNAVAILABLE, SOURCE_UNAVAILABLE, TICK_CAPACITY, DESTINATION_UNAVAILABLE, DISABLED,
        DESTINATION_STALE, SOURCE_CHANGED, DESTINATION_CHANGED
    }

    public record ProfileRejected(SampleRepository.ProfileError cause) implements PreviewFailure {}
    public record PlanRejected(StraightSamplePlan.Error cause) implements PreviewFailure {}
    public record PreviewMemory(MemoryError cause) implements PreviewFailure {}
    public record InspectionRejected(StraightSamplePlan.InspectionError cause) implements PreviewFailure {}

    public static final int SURVEY_READ_LIMIT = 512;

    public record Survey(int total, StraightSamplePlan.Inspection observation) {}

    /** Read-only, bounded result; does not retain the owned motif or any live world reference. */
    public record Preview(SpatialZone source, Cuboid bounds, int period, int width, int height,
            int cellCount, List<RepeatingSampleProfile.StateCount> states) {}

    private final Thread owner = Thread.currentThread();
    private final SampleCaptureGate gate;
    private final SampleRepository repository;
    private final Option<WorldZoneSession> world;
    private final MemoryBudget budget;
    private boolean closed;
    private boolean busy;
    private boolean previewed;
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
                new SampleRepository(maxSamples), none(), budget);
    }

    private SampleCaptureService(SampleCaptureGate gate, SampleRepository repository,
            Option<WorldZoneSession> world, MemoryBudget budget) {
        this.gate = gate;
        this.repository = repository;
        this.world = world;
        this.budget = budget;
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
                        Result<SampleCaptureService, OpenFailure> result = ok(new SampleCaptureService(gate, staged, some(zones), budget));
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
        previewed = false;
    }

    /** Successful publication retains the new evidence; refusal closes only the new sample. */
    public Result<SpatialZone, Failure> capture(PlayerZoneAccess access, RealmZoneTargets.Target expected,
            Predicate<SpatialZone> visible, BlockSample.Reader reader) {
        checkOpen();
        busy = true;
        try {
            return gate.capture(access, expected, visible, reader)
                    .<Failure>mapErr(CaptureFailure::new).andThen(this::publish);
        } finally {
            busy = false;
        }
    }

    /**
     * Trusted server-only preview. Persistent service is bound to the registry from open().
     * One admitted calculation per world tick, including failed attempts. Reuses the
     * existing sample budget and hard capture-size limit. No world reads or mutations.
     * The caller authenticates the live player and validates destination world bounds.
     */
    public Result<Preview, PreviewFailure> preview(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible,
            Cuboid destination, SampleRepeat.Axis axis, int length) {
        return withPlan(actor, dimension, expected, visible, destination, axis, length,
                (profile, plan) -> plan.stateCounts(budget).<PreviewFailure>mapErr(PreviewMemory::new)
                        .map(states -> new Preview(plan.source(), plan.bounds(), profile.period(),
                                profile.width(), profile.height(), plan.cellCount(), states)));
    }

    /** Explicit owned destination, bounded loaded-only observation, no retained survey state. */
    public Result<Survey, PreviewFailure> survey(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, RealmZoneTargets.Target destination,
            Predicate<SpatialZone> visible, SampleRepeat.Axis axis, int length, int start,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        checkOpen();
        requireNonNull(actor);
        requireNonNull(dimension);
        requireNonNull(destination);
        requireNonNull(reader);
        requireNonNull(isAir);
        if (!(world instanceof Some<WorldZoneSession>(var session))) {
            return err(PreviewAdmission.WORLD_UNAVAILABLE);
        }
        var access = session.access(actor, dimension);
        if (!dimension.equals(destination.dimension())
                || !(access.inspect(destination.id()) instanceof Some<SpatialZone>(var target))) {
            return err(PreviewAdmission.DESTINATION_UNAVAILABLE);
        }
        return withPlan(actor, dimension, expected, visible, target.definition().bounds(), axis, length,
                (profile, plan) -> {
                    if (!visible.test(target)) {
                        return err(PreviewAdmission.DESTINATION_UNAVAILABLE);
                    }
                    if (!target.revision().equals(destination.revision())) {
                        return err(PreviewAdmission.DESTINATION_STALE);
                    }
                    if (!access.inspect(target.id()).filter(visible).isSomeAnd(target::equals)) {
                        return err(PreviewAdmission.DESTINATION_CHANGED);
                    }
                    if (!access.inspect(plan.source().id()).filter(visible).isSomeAnd(plan.source()::equals)) {
                        return err(PreviewAdmission.SOURCE_CHANGED);
                    }
                    return plan.inspect(start, SURVEY_READ_LIMIT, reader, isAir)
                            .<PreviewFailure>mapErr(InspectionRejected::new)
                            .andThen(observation -> {
                                if (!access.inspect(plan.source().id()).filter(visible).isSomeAnd(plan.source()::equals)) {
                                    return err(PreviewAdmission.SOURCE_CHANGED);
                                }
                                if (!access.inspect(target.id()).filter(visible).isSomeAnd(target::equals)) {
                                    return err(PreviewAdmission.DESTINATION_CHANGED);
                                }
                                return ok(new Survey(plan.cellCount(), observation));
                            });
                });
    }

    private <T> Result<T, PreviewFailure> withPlan(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible,
            Cuboid destination, SampleRepeat.Axis axis, int length,
            BiFunction<RepeatingSampleProfile, StraightSamplePlan, Result<T, PreviewFailure>> operation) {
        checkOpen();
        requireNonNull(actor);
        requireNonNull(dimension);
        requireNonNull(expected);
        requireNonNull(visible);
        requireNonNull(destination);
        requireNonNull(axis);
        if (!(world instanceof Some<WorldZoneSession>(var session))) {
            return err(PreviewAdmission.WORLD_UNAVAILABLE);
        }
        busy = true;
        try {
            if (!dimension.equals(expected.dimension())
                    || !session.access(actor, dimension).inspect(expected.id()).isSomeAnd(visible)) {
                return err(PreviewAdmission.SOURCE_UNAVAILABLE);
            }
            if (previewed) {
                return err(PreviewAdmission.TICK_CAPACITY);
            }
            previewed = true;
            return session.extractCurrentProfile(repository, actor, expected, axis, budget)
                    .<PreviewFailure>mapErr(ProfileRejected::new)
                    .andThen(profile -> {
                        try (profile) {
                            return StraightSamplePlan.create(profile, destination.min(), length, destination,
                                    SampleArchiveCodec.MAX_BLOCKS)
                                    .<PreviewFailure>mapErr(PlanRejected::new)
                                    .andThen(plan -> operation.apply(profile, plan));
                        }
                    });
        } finally {
            busy = false;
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
        if (busy) {
            throw new IllegalStateException("Sample capture service cannot reenter");
        }
    }
}
