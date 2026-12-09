package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.BiFunction;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.RepeatingSampleProfile;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat;
import io.github.f000nkkk.livingrealms.core.knowledge.PlanInspectionSession;
import io.github.f000nkkk.livingrealms.core.knowledge.PlanInspectionMap;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability;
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

    public sealed interface PreviewFailure permits PreviewAdmission, ProfileRejected, PlanRejected, PreviewMemory, InspectionRejected, SurveyStateRejected {}

    public enum PreviewAdmission implements PreviewFailure {
        WORLD_UNAVAILABLE, SOURCE_UNAVAILABLE, TICK_CAPACITY, DESTINATION_UNAVAILABLE, DISABLED,
        DESTINATION_STALE, SOURCE_CHANGED, DESTINATION_CHANGED, SURVEY_BUSY, SURVEY_UNAVAILABLE, INVALID_CELL
    }

    public record ProfileRejected(SampleRepository.ProfileError cause) implements PreviewFailure {}
    public record PlanRejected(StraightSamplePlan.Error cause) implements PreviewFailure {}
    public record PreviewMemory(MemoryError cause) implements PreviewFailure {}
    public record InspectionRejected(StraightSamplePlan.InspectionError cause) implements PreviewFailure {}
    public record SurveyStateRejected(PlanInspectionSession.Error cause) implements PreviewFailure {}

    public static final int SURVEY_READ_LIMIT = 512;
    public static final int SURVEY_PAGE_LIMIT = 512;

    public record Survey(int total, StraightSamplePlan.Inspection observation) {}

    /** Detached metadata only, not an approved blueprint or current world snapshot. */
    public record CompletedSurvey(SpatialZone source, SpatialZone destination, Cuboid bounds,
            SampleRepeat.Axis axis, int length, Survey survey, StraightSamplePlan.Markers markers) {}

    /** Detached historical page in longitudinal/transverse/vertical index order. */
    public record CompletedPage(UUID surveyId, CompletedSurvey survey, int start,
            List<StraightSamplePlan.Observation> observations) {
        public CompletedPage {
            requireNonNull(surveyId);
            requireNonNull(survey);
            observations = List.copyOf(observations);
        }

        public int next() {
            return start + observations.size();
        }
    }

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
    private Option<ActiveSurvey> activeSurvey = none();
    private record CompletedEntry(UUID surveyId, CompletedSurvey value, WorldZoneSession world, PlanInspectionMap map,
            Result<List<RepeatingSampleProfile.StateCount>, MemoryError> placements) {}
    private Option<CompletedEntry> completedSurvey = none();

    private record ActiveSurvey(RepeatingSampleProfile profile, StraightSamplePlan plan,
            SpatialZone destination, WorldZoneSession world, SampleRepeat.Axis axis, int length,
            PlanInspectionMap map) implements AutoCloseable {
        boolean belongsTo(UUID actor, NamespacedId dimension) {
            return plan.source().owner().equals(actor) && plan.source().definition().dimension().equals(dimension);
        }

        @Override
        public void close() {
            try (var motif = profile) {
                map.close();
            }
        }
    }

    @FunctionalInterface
    private interface SurveyAction<T> {
        Result<T, PreviewFailure> apply(RepeatingSampleProfile profile, StraightSamplePlan plan,
                SpatialZone target, PlayerZoneAccess access, WorldZoneSession world);
    }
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
        return withPlan(actor, dimension, expected, visible, destination, axis, length, false,
                (profile, plan) -> plan.stateCounts(budget).<PreviewFailure>mapErr(PreviewMemory::new)
                        .map(states -> new Preview(plan.source(), plan.bounds(), profile.period(),
                                profile.width(), profile.height(), plan.cellCount(), states)));
    }

    /** Explicit owned destination, bounded loaded-only observation, no retained survey state. */
    public Result<Survey, PreviewFailure> survey(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, RealmZoneTargets.Target destination,
            Predicate<SpatialZone> visible, SampleRepeat.Axis axis, int length, int start,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        requireNonNull(reader);
        requireNonNull(isAir);
        return withSurveyPlan(actor, dimension, expected, destination, visible, axis, length, false,
                (profile, plan, target, access, world) -> plan.inspect(start, SURVEY_READ_LIMIT, reader, isAir)
                        .<PreviewFailure>mapErr(InspectionRejected::new)
                        .andThen(observation -> validateSurvey(access, visible, plan, target)
                                .map(ignored -> new Survey(plan.cellCount(), observation))));
    }

    /** At most one retained survey per world; no queued requests or retained reader callbacks. */
    public Result<Survey, PreviewFailure> beginSurvey(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, RealmZoneTargets.Target destination,
            Predicate<SpatialZone> visible, SampleRepeat.Axis axis, int length) {
        checkOpen();
        if (activeSurvey.isSome()) {
            return err(PreviewAdmission.SURVEY_BUSY);
        }
        return withSurveyPlan(actor, dimension, expected, destination, visible, axis, length, true,
                (profile, plan, target, access, world) -> PlanInspectionMap.create(plan, budget)
                        .<PreviewFailure>mapErr(PreviewMemory::new)
                        .map(map -> SurveyMapTransfer.retain(map, owned -> {
                            closeCompletedSurvey();
                            var initial = new Survey(plan.cellCount(),
                                    new StraightSamplePlan.Inspection(0, 0, 0, 0, 0, 0, 0));
                            activeSurvey = some(new ActiveSurvey(profile, plan, target, world, axis, length, owned));
                            return initial;
                        }, PlanInspectionMap::close)));
    }

    /** Owner tick entry; a successful complete result or any failed batch retires the motif. */
    public Result<Survey, PreviewFailure> advanceSurvey(UUID actor, NamespacedId dimension,
            Predicate<SpatialZone> visible, BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        checkOpen();
        requireNonNull(actor);
        requireNonNull(dimension);
        requireNonNull(visible);
        requireNonNull(reader);
        requireNonNull(isAir);
        if (!(activeSurvey instanceof Some<ActiveSurvey>(var active)) || !active.belongsTo(actor, dimension)) {
            return err(PreviewAdmission.SURVEY_UNAVAILABLE);
        }
        if (previewed) {
            return err(PreviewAdmission.TICK_CAPACITY);
        }
        previewed = true;
        busy = true;
        boolean keep = false;
        try {
            var access = active.world().access(actor, dimension);
            var result = validateSurvey(access, visible, active.plan(), active.destination())
                    .andThen(ignored -> active.map().advance(SURVEY_READ_LIMIT, reader, isAir)
                            .<PreviewFailure>mapErr(SurveyStateRejected::new))
                    .andThen(observation -> validateSurvey(access, visible, active.plan(), active.destination())
                            .map(valid -> new Survey(active.plan().cellCount(), observation)));
            keep = result.isOk() && active.map().committedCells() < active.plan().cellCount();
            if (!keep) {
                result.inspect(value -> {
                    var entry = new CompletedEntry(UUID.randomUUID(), new CompletedSurvey(active.plan().source(),
                            active.destination(), active.plan().bounds(), active.axis(), active.length(), value,
                            active.map().markers()), active.world(), active.map(), active.map().placementCounts(budget));
                    // Retire the motif before publishing the read-only historical map.
                    active.profile().close();
                    activeSurvey = none();
                    completedSurvey = some(entry);
                });
            }
            return result;
        } finally {
            try {
                if (!keep) {
                    closeActiveSurvey();
                }
            } finally {
                busy = false;
            }
        }
    }

    /**
     * Return only the latest completed observation in the caller's current source scope.
     * Retire stale evidence on a matching owner's request. No world reads or retained motif.
     */
    public Result<CompletedSurvey, PreviewFailure> completedSurvey(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible) {
        return validatedCompleted(actor, dimension, expected, visible).map(CompletedEntry::value);
    }

    /** Detached identity and metadata from one authorized completed publication. */
    public record CompletedPublication(UUID surveyId, CompletedSurvey survey) {}

    public Result<CompletedPublication, PreviewFailure> completedPublication(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible) {
        return validatedCompleted(actor, dimension, expected, visible)
                .map(entry -> new CompletedPublication(entry.surveyId(), entry.value()));
    }

    /**
     * Read historical placement counts for one exact authorized completed survey.
     * Scratch refusal is distinct from an empty list; it never discards the
     * completed observation. No inventory conversion or construction approval.
     */
    public Result<List<RepeatingSampleProfile.StateCount>, PreviewFailure> completedPlacementCounts(
            UUID actor, NamespacedId dimension, RealmZoneTargets.Target expected,
            Predicate<SpatialZone> visible, UUID surveyId) {
        requireNonNull(surveyId);
        return validatedCompleted(actor, dimension, expected, visible).andThen(entry -> {
            if (!surveyId.equals(entry.surveyId())) {
                return err(PreviewAdmission.SURVEY_UNAVAILABLE);
            }
            return entry.placements().<PreviewFailure>mapErr(PreviewMemory::new);
        });
    }

    public sealed interface MaterialFailure permits MaterialSurveyRejected, MaterialResolutionRejected, MaterialStockRejected {}

    public record MaterialSurveyRejected(PreviewFailure cause) implements MaterialFailure {}

    public record MaterialResolutionRejected(PlacementMaterialDemand.Failure cause) implements MaterialFailure {}

    public record MaterialStockRejected(PlacementMaterialAvailability.Failure cause) implements MaterialFailure {}

    /**
     * Trusted owner-thread item-demand query. The resolver is read-only and
     * may not reenter this service. Revalidate the survey after resolving.
     */
    public Result<List<PlacementMaterialDemand.ItemCount>, MaterialFailure> completedMaterialDemand(
            UUID actor, NamespacedId dimension, RealmZoneTargets.Target expected, Predicate<SpatialZone> visible,
            UUID surveyId, PlacementMaterialDemand.Resolver resolver) {
        requireNonNull(resolver);
        return completedPlacementCounts(actor, dimension, expected, visible, surveyId)
                .<MaterialFailure>mapErr(MaterialSurveyRejected::new)
                .andThen(states -> {
                    Result<List<PlacementMaterialDemand.ItemCount>, PlacementMaterialDemand.Failure> demand;
                    busy = true;
                    try {
                        demand = PlacementMaterialDemand.resolve(states, resolver, budget);
                    } finally {
                        busy = false;
                    }
                    return demand.<MaterialFailure>mapErr(MaterialResolutionRejected::new)
                            .andThen(items -> completedPlacementCounts(actor, dimension, expected, visible, surveyId)
                                    .<MaterialFailure>mapErr(MaterialSurveyRejected::new).map(ignored -> items));
                });
    }

    /** Trusted owner-thread comparison against a stable authorized inventory snapshot.
     * The reader is read-only and nonreentrant. This is not a reservation.
     */
    public Result<List<PlacementMaterialAvailability.Line>, MaterialFailure> completedMaterialAvailability(
            UUID actor, NamespacedId dimension, RealmZoneTargets.Target expected, Predicate<SpatialZone> visible,
            UUID surveyId, PlacementMaterialDemand.Resolver resolver, PlacementMaterialAvailability.Reader reader) {
        requireNonNull(reader);
        return completedMaterialDemand(actor, dimension, expected, visible, surveyId, resolver)
                .andThen(items -> {
                    Result<List<PlacementMaterialAvailability.Line>, PlacementMaterialAvailability.Failure> report;
                    busy = true;
                    try {
                        report = PlacementMaterialAvailability.compare(items, reader);
                    } finally {
                        busy = false;
                    }
                    return report.<MaterialFailure>mapErr(MaterialStockRejected::new)
                            .andThen(lines -> completedPlacementCounts(actor, dimension, expected, visible, surveyId)
                                    .<MaterialFailure>mapErr(MaterialSurveyRejected::new).map(ignored -> lines));
                });
    }

    /** Historical cell query; no raw map or borrowed storage escapes the service. */
    public Result<Option<StraightSamplePlan.Observation>, PreviewFailure> completedCell(UUID actor,
            NamespacedId dimension, RealmZoneTargets.Target expected, Predicate<SpatialZone> visible, int index) {
        return validatedCompleted(actor, dimension, expected, visible).andThen(entry -> {
            if (index < 0 || index >= entry.map().cellCount()) {
                return err(PreviewAdmission.INVALID_CELL);
            }
            return ok(entry.map().observationAt(index));
        });
    }

    /**
     * Read a bounded detached page with one authorization check and no world reads.
     * Pass None on the first request and the returned survey ID on subsequent requests
     * to prevent joining pages from different surveys of the same zones.
     */
    public Result<CompletedPage, PreviewFailure> completedPage(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible,
            Option<UUID> surveyId, int start, int limit) {
        requireNonNull(surveyId);
        return validatedCompleted(actor, dimension, expected, visible).andThen(entry -> {
            if (surveyId.isSomeAnd(id -> !id.equals(entry.surveyId()))) {
                return err(PreviewAdmission.SURVEY_UNAVAILABLE);
            }
            int total = entry.map().cellCount();
            if (start < 0 || start >= total || limit <= 0 || limit > SURVEY_PAGE_LIMIT) {
                return err(PreviewAdmission.INVALID_CELL);
            }
            int count = Math.min(limit, total - start);
            var observations = new ArrayList<StraightSamplePlan.Observation>(count);
            for (int offset = 0; offset < count; offset++) {
                // CompletedEntry is published only after the entire prefix is committed.
                observations.add(entry.map().observationAt(start + offset).toOptional().orElseThrow());
            }
            return ok(new CompletedPage(entry.surveyId(), entry.value(), start, observations));
        });
    }

    private Result<CompletedEntry, PreviewFailure> validatedCompleted(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible) {
        checkOpen();
        requireNonNull(actor);
        requireNonNull(dimension);
        requireNonNull(expected);
        requireNonNull(visible);
        if (!(completedSurvey instanceof Some<CompletedEntry>(var entry))) {
            return err(PreviewAdmission.SURVEY_UNAVAILABLE);
        }
        var completed = entry.value();
        if (!completed.source().owner().equals(actor)
                || !completed.source().definition().dimension().equals(dimension)
                || !expected.equals(new RealmZoneTargets.Target(completed.source().id(), dimension,
                        completed.source().revision()))) {
            return err(PreviewAdmission.SURVEY_UNAVAILABLE);
        }
        busy = true;
        try {
            var access = entry.world().access(actor, dimension);
            var validation = validateSurvey(access, visible, completed.source(), completed.destination());
            if (validation.isErr()) {
                closeCompletedSurvey();
            }
            return validation.map(ignored -> entry);
        } finally {
            busy = false;
        }
    }

    /** Explicit cancellation is scoped to the original owner/dimension, even after disconnect. */
    public boolean cancelSurvey(UUID actor, NamespacedId dimension) {
        checkOpen();
        requireNonNull(actor);
        requireNonNull(dimension);
        if (!(activeSurvey instanceof Some<ActiveSurvey>(var active)) || !active.belongsTo(actor, dimension)) {
            return false;
        }
        closeActiveSurvey();
        return true;
    }

    private void closeCompletedSurvey() {
        completedSurvey.inspect(entry -> entry.map().close());
        completedSurvey = none();
    }

    private void closeActiveSurvey() {
        activeSurvey.inspect(ActiveSurvey::close);
        activeSurvey = none();
    }

    private <T> Result<T, PreviewFailure> withSurveyPlan(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, RealmZoneTargets.Target destination,
            Predicate<SpatialZone> visible, SampleRepeat.Axis axis, int length, boolean retainOnSuccess,
            SurveyAction<T> operation) {
        checkOpen();
        requireNonNull(actor);
        requireNonNull(dimension);
        requireNonNull(destination);
        if (!(world instanceof Some<WorldZoneSession>(var session))) {
            return err(PreviewAdmission.WORLD_UNAVAILABLE);
        }
        var access = session.access(actor, dimension);
        if (!dimension.equals(destination.dimension())
                || !(access.inspect(destination.id()) instanceof Some<SpatialZone>(var target))) {
            return err(PreviewAdmission.DESTINATION_UNAVAILABLE);
        }
        return withPlan(actor, dimension, expected, visible, target.definition().bounds(), axis, length,
                retainOnSuccess, (profile, plan) -> {
                    if (!visible.test(target)) {
                        return err(PreviewAdmission.DESTINATION_UNAVAILABLE);
                    }
                    if (!target.revision().equals(destination.revision())) {
                        return err(PreviewAdmission.DESTINATION_STALE);
                    }
                    // Destination first preserves the original pre-read admission ordering.
                    if (!access.inspect(target.id()).filter(visible).isSomeAnd(target::equals)) {
                        return err(PreviewAdmission.DESTINATION_CHANGED);
                    }
                    if (!access.inspect(plan.source().id()).filter(visible).isSomeAnd(plan.source()::equals)) {
                        return err(PreviewAdmission.SOURCE_CHANGED);
                    }
                    return operation.apply(profile, plan, target, access, session);
                });
    }

    private static Result<Unit, PreviewFailure> validateSurvey(PlayerZoneAccess access, Predicate<SpatialZone> visible,
            StraightSamplePlan plan, SpatialZone target) {
        return validateSurvey(access, visible, plan.source(), target);
    }

    private static Result<Unit, PreviewFailure> validateSurvey(PlayerZoneAccess access, Predicate<SpatialZone> visible,
            SpatialZone source, SpatialZone target) {
        if (!access.inspect(source.id()).filter(visible).isSomeAnd(source::equals)) {
            return err(PreviewAdmission.SOURCE_CHANGED);
        }
        if (!access.inspect(target.id()).filter(visible).isSomeAnd(target::equals)) {
            return err(PreviewAdmission.DESTINATION_CHANGED);
        }
        return ok();
    }

    private <T> Result<T, PreviewFailure> withPlan(UUID actor, NamespacedId dimension,
            RealmZoneTargets.Target expected, Predicate<SpatialZone> visible,
            Cuboid destination, SampleRepeat.Axis axis, int length, boolean retainOnSuccess,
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
                        boolean retained = false;
                        try {
                            var result = StraightSamplePlan.create(profile, destination.min(), length, destination,
                                    SampleArchiveCodec.MAX_BLOCKS)
                                    .<PreviewFailure>mapErr(PlanRejected::new)
                                    .andThen(plan -> operation.apply(profile, plan));
                            retained = retainOnSuccess && result.isOk();
                            return result;
                        } finally {
                            if (!retained) {
                                profile.close();
                            }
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
        try (var samples = repository) {
            try {
                closeActiveSurvey();
            } finally {
                closeCompletedSurvey();
            }
        }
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
