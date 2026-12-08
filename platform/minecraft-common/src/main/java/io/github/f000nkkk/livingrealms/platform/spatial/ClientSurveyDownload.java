package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.ClientPacketScope;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One historical map download. The caller authenticates packet origin and attempt correlation. */
public final class ClientSurveyDownload implements AutoCloseable {

    public record Context(Object connection, Object world, UUID subscription, RealmZoneTargets.Target source) {
        public Context {
            requireNonNull(connection);
            requireNonNull(world);
            requireNonNull(subscription);
            requireNonNull(source);
        }

        public boolean matches(Context other) {
            return ClientPacketScope.matches(connection, other.connection)
                    && ClientPacketScope.matches(world, other.world)
                    && subscription.equals(other.subscription) && source.equals(other.source);
        }

        boolean admits(SurveyPageDelivery.Scope scope) {
            return subscription.equals(scope.session()) && source.dimension().equals(scope.dimension())
                    && source.id().equals(scope.source()) && source.revision().equals(scope.sourceRevision());
        }
    }

    public enum State { IDLE, READY, WAITING, COMPLETE, FAILED }

    public record Status(State state, Option<ClientSurveySession.Progress> progress) {}

    private final Thread owner = Thread.currentThread();
    private final ClientSurveySession session;
    private Option<Context> context = none();
    private Option<UUID> surveyId = none();
    private State state = State.IDLE;

    public ClientSurveyDownload(MemoryBudget budget) {
        session = new ClientSurveySession(requireNonNull(budget));
    }

    /** Identical context preserves state, including terminal failure; no automatic restart loop. */
    public boolean synchronize(Option<Context> current) {
        checkOwner();
        requireNonNull(current);
        if (context.isSomeAnd(previous -> current.isSomeAnd(previous::matches))) {
            return false;
        }
        clear();
        current.inspect(value -> {
            context = some(value);
            state = State.READY;
        });
        return true;
    }

    /** Explicit refresh only, using an independently obtained eligible context. */
    public void restart(Context current) {
        checkOwner();
        requireNonNull(current);
        clear();
        synchronize(some(current));
    }

    /** At most one logical read outstanding. Transport owns finite attempt retries. */
    public Option<SurveyPageRequest> nextRequest() {
        checkOwner();
        if (state != State.READY) {
            return none();
        }
        var expected = context.toOptional().orElseThrow();
        int start = session.progress().map(ClientSurveySession.Progress::committed).unwrapOr(0);
        state = State.WAITING;
        return some(new SurveyPageRequest(expected.subscription(), surveyId, start));
    }

    /**
     * Called only for a transport-correlated reply. Recheck independent live
     * context before any admission. First reply supplies server-authorized
     * destination/geometry; subsequent pages must match the admitted map exactly.
     */
    public boolean accept(Option<Context> current, SurveyPageDelivery delivery) {
        checkOwner();
        requireNonNull(delivery);
        synchronize(current);
        if (state != State.WAITING) {
            return false;
        }
        var expected = context.toOptional().orElseThrow();
        var page = delivery.page();
        var scope = delivery.scope();
        int committed = session.progress().map(ClientSurveySession.Progress::committed).unwrapOr(0);
        if (!expected.admits(scope) || page.start() != committed
                || !SurveyPageCodec.validRange(page.total(), page.start(), page.observations().size())
                || !scope.bounds().fitsVolume(page.total()) || scope.bounds().volume() != page.total()) {
            fail();
            return false;
        }
        if (surveyId.isNone()) {
            if (session.begin(new ClientSurveySession.Context(expected.connection(), expected.world(),
                    scope, page.surveyId())).isErr()) {
                fail();
                return false;
            }
            surveyId = some(page.surveyId());
        }
        if (session.accept(expected.connection(), expected.world(), delivery).isErr()) {
            fail();
            return false;
        }
        state = page.start() + page.observations().size() == page.total() ? State.COMPLETE : State.READY;
        return true;
    }

    /** A terminal transport refusal/timeout retires even an incomplete map. */
    public void transportFailed() {
        checkOwner();
        if (state == State.WAITING) {
            fail();
        }
    }

    public State state() {
        checkOwner();
        return state;
    }

    public Status status() {
        checkOwner();
        return new Status(state, session.progress());
    }

    public Option<ClientSurveySession.Progress> progress() {
        checkOwner();
        return session.progress();
    }

    public Option<Observation> observationAt(int index) {
        checkOwner();
        return session.observationAt(index);
    }

    /** Render only while current independently validated context remains eligible. */
    public <T> void prepareRender(Option<Context> current, SurveyNativeProjection<T> projection, Cuboid visible) {
        checkOwner();
        requireNonNull(projection);
        requireNonNull(visible);
        synchronize(current);
        projection.prepare(session, visible);
    }

    private void fail() {
        session.clear();
        surveyId = none();
        state = State.FAILED;
    }

    public void clear() {
        checkOwner();
        session.clear();
        context = none();
        surveyId = none();
        state = State.IDLE;
    }

    @Override
    public void close() {
        clear();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Survey download belongs to another thread");
        }
    }
}
