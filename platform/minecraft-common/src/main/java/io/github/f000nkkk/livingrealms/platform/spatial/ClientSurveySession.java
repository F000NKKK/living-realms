package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.ui.ClientPacketScope;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Owns at most one client survey map. Call on the client thread only.
 * Only a trusted, current feature context may begin a survey; incoming pages
 * cannot establish or replace that context. Validate live context before ingress
 * and render, and clear on disconnect or loss of eligibility.
 */
public final class ClientSurveySession implements AutoCloseable {

    public record Context(Object connection, Object world, SurveyPageDelivery.Scope scope, UUID surveyId) {
        public Context {
            requireNonNull(connection);
            requireNonNull(world);
            requireNonNull(scope);
            requireNonNull(surveyId);
        }

        boolean matches(Context other) {
            return ClientPacketScope.matches(connection, other.connection)
                    && ClientPacketScope.matches(world, other.world)
                    && scope.equals(other.scope) && surveyId.equals(other.surveyId);
        }
    }

    public record Progress(int total, int committed) {}

    public sealed interface CacheFailure permits CacheAdmission, CacheMemoryRejected {}
    public enum CacheAdmission implements CacheFailure { NO_ACTIVE_SURVEY }
    public record CacheMemoryRejected(MemoryError cause) implements CacheFailure {}
    public record CacheProgress(int scanned, int committed, int total, int markers) {}

    private record Entry(Context context, ClientSurveyMap map) {}

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private Option<Entry> active = none();
    private Option<SurveyMarkerCache> cache = none();

    public ClientSurveySession(MemoryBudget budget) {
        this.budget = requireNonNull(budget);
    }

    /**
     * Trusted admission, not a packet callback. An identical context preserves
     * progress. A transition retires old data before reserving replacement memory;
     * refusal leaves no stale map and never overlaps two full reservations.
     */
    public Result<Unit, ClientSurveyMap.Failure> begin(Context current) {
        checkOwner();
        requireNonNull(current);
        if (active.isSomeAnd(entry -> entry.context().matches(current))) {
            return ok();
        }
        clear();
        return ClientSurveyMap.create(current.scope(), current.surveyId(), budget)
                .andThen(map -> {
                    active = some(new Entry(current, map));
                    return ok();
                });
    }

    /** None means disconnected, wrong wand mode, closed feature or otherwise ineligible. */
    public void validate(Option<Context> current) {
        checkOwner();
        requireNonNull(current);
        if (active.isSomeAnd(entry -> !current.isSomeAnd(entry.context()::matches))) {
            clear();
        }
    }

    /** Packet source identities are captured at ingress, not reconstructed from the current world. */
    public Result<Unit, ClientSurveyMap.Admission> accept(Object sourceConnection, Object sourceWorld,
            SurveyPageDelivery delivery) {
        checkOwner();
        requireNonNull(delivery);
        return active.filter(entry ->
                        ClientPacketScope.matches(entry.context().connection(), sourceConnection)
                        && ClientPacketScope.matches(entry.context().world(), sourceWorld))
                .okOr(ClientSurveyMap.Admission.SCOPE).andThen(entry -> entry.map().accept(delivery));
    }

    public Option<Progress> progress() {
        checkOwner();
        return active.map(entry -> new Progress(entry.map().cellCount(), entry.map().committedCells()));
    }

    /** No raw map ownership escapes the session. */
    public Option<Observation> observationAt(int index) {
        checkOwner();
        return active.andThen(entry -> entry.map().observationAt(index));
    }

    /** Project only current owned evidence; caller validates live context before rendering. */
    public Result<SurveyProjection.Batch, SurveyProjection.Error> project(int start, Cuboid visible) {
        checkOwner();
        return active.okOr(SurveyProjection.Error.NO_ACTIVE_SURVEY)
                .andThen(entry -> SurveyProjection.project(entry.map(), entry.context().scope(), start, visible));
    }

    /** Lazy LRMS admission and one bounded scan. A fixed view reuses the already scanned prefix. */
    public Result<CacheProgress, CacheFailure> advanceCache(Cuboid visible) {
        checkOwner();
        requireNonNull(visible);
        return active.<CacheFailure>okOr(CacheAdmission.NO_ACTIVE_SURVEY).andThen(entry ->
                cache.<Result<SurveyMarkerCache, CacheFailure>>match(existing -> ok(existing),
                        () -> SurveyMarkerCache.create(entry.map().cellCount(), visible, budget)
                                .<CacheFailure>mapErr(CacheMemoryRejected::new)
                                .inspect(created -> cache = some(created)))
                        .map(current -> current.advance(entry.map(), entry.context().scope(), visible)));
    }

    /** Opaque identity changes on view reset or replacement, not on append. */
    public Option<Object> renderGeneration() {
        checkOwner();
        return cache.map(SurveyMarkerCache::generation);
    }

    /** Detached marker read; no owned memory or mutable view escapes. */
    public Option<SurveyProjection.Marker> cachedMarkerAt(int index) {
        checkOwner();
        return cache.andThen(current -> current.markerAt(index));
    }

    /**
     * Read cached unit-cube instances into a reusable caller-owned array.
     * Call advanceCache for the current view before use; discard copied batches on view/context changes.
     */
    public Result<SurveyRenderInstances.Batch, SurveyRenderInstances.Error> copyRenderInstances(int start, int[] target) {
        checkOwner();
        requireNonNull(target);
        return cache.okOr(SurveyRenderInstances.Error.NO_CACHE)
                .andThen(current -> current.copyInstances(start, target));
    }

    public void clear() {
        checkOwner();
        cache.inspect(SurveyMarkerCache::close);
        cache = none();
        active.inspect(entry -> entry.map().close());
        active = none();
    }

    /** Release resources; a later explicit trusted begin may reuse this controller. */
    @Override
    public void close() {
        clear();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Client survey session belongs to another thread");
        }
    }
}
