package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ClientSurveySessionTest {

    private static final UUID SESSION = new UUID(0, 1);
    private static final UUID SURVEY = new UUID(0, 2);
    private static final UUID SOURCE = new UUID(0, 3);
    private static final UUID DESTINATION = new UUID(0, 4);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final Revision REV = new Revision(1);
    private static final int TOTAL = 4;
    private static final ClientSurveyMap.Admission SCOPE = ClientSurveyMap.Admission.SCOPE;

    private static SurveyPageDelivery.Scope scope(int total) {
        return new SurveyPageDelivery.Scope(SESSION, WORLD, SOURCE, REV, DESTINATION, REV,
                new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(total - 1, 0, 0)), Axis.X);
    }

    private static ClientSurveySession.Context context(Object connection, Object world) {
        return new ClientSurveySession.Context(connection, world, scope(TOTAL), SURVEY);
    }

    private static SurveyPageDelivery page(ClientSurveySession.Context context, int start, Observation value) {
        return new SurveyPageDelivery(context.scope(), new SurveyPageCodec.Page(context.surveyId(),
                (int) context.scope().bounds().volume(), start, List.of(value)));
    }

    @Test
    void rejectsOffThreadMapAndRenderOperationsWithoutChangingOwnedEvidence() {
        var current = context(new Object(), new Object());
        var first = page(current, 0, Observation.PLACEMENT);
        var visible = current.scope().bounds();
        var budget = new MemoryBudget(4096);
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.begin(current).isOk());
            assertTrue(session.accept(current.connection(), current.world(), first).isOk());
            assertTrue(session.advanceCache(visible).isOk());
            var generation = session.renderGeneration();
            assertTrue(generation.isSome());
            CompletableFuture.runAsync(() -> {
                assertThrows(IllegalStateException.class, () -> session.begin(current));
                assertThrows(IllegalStateException.class, () -> session.validate(some(current)));
                assertThrows(IllegalStateException.class, () ->
                        session.accept(current.connection(), current.world(), first));
                assertThrows(IllegalStateException.class, session::progress);
                assertThrows(IllegalStateException.class, () -> session.observationAt(0));
                assertThrows(IllegalStateException.class, () -> session.project(0, visible));
                assertThrows(IllegalStateException.class, () -> session.advanceCache(visible));
                assertThrows(IllegalStateException.class, session::renderGeneration);
                assertThrows(IllegalStateException.class, () -> session.cachedMarkerAt(0));
                assertThrows(IllegalStateException.class, () -> session.copyRenderInstances(0, new int[4]));
            }).join();
            assertEquals(some(new ClientSurveySession.Progress(TOTAL, 1)), session.progress());
            assertEquals(some(Observation.PLACEMENT), session.observationAt(0));
            assertEquals(generation, session.renderGeneration());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void acceptsOnlyLiveSourceAndTrustedBeginPreservesProgress() {
        // Equal values, distinct identities: equals must never admit a packet.
        Object connection = new String("connection");
        Object world = new String("world");
        Object otherConnection = new String("connection");
        Object otherWorld = new String("world");
        var current = context(connection, world);
        var first = page(current, 0, Observation.PLACEMENT);
        var budget = new MemoryBudget(TOTAL);
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.progress().isNone());
            assertTrue(session.observationAt(0).isNone());
            assertTrue(session.accept(connection, world, first).isErrAnd(SCOPE::equals));
            session.validate(none());
            assertTrue(session.begin(current).isOk());
            assertEquals(TOTAL, budget.reservedBytes());
            assertEquals(some(new ClientSurveySession.Progress(TOTAL, 0)), session.progress());
            assertTrue(session.accept(otherConnection, world, first).isErrAnd(SCOPE::equals));
            assertTrue(session.accept(connection, otherWorld, first).isErrAnd(SCOPE::equals));
            assertTrue(session.accept(null, world, first).isErrAnd(SCOPE::equals));
            assertTrue(session.accept(connection, null, first).isErrAnd(SCOPE::equals));
            assertTrue(session.accept(connection, world, first).isOk());
            assertEquals(some(Observation.PLACEMENT), session.observationAt(0));
            assertTrue(session.observationAt(1).isNone());
            assertTrue(session.begin(context(connection, world)).isOk());
            session.validate(some(context(connection, world)));
            assertEquals(some(new ClientSurveySession.Progress(TOTAL, 1)), session.progress());
            assertEquals(1, budget.snapshot().activeReservations());
            assertTrue(session.accept(connection, world, first).isErrAnd(ClientSurveyMap.Admission.ORDER::equals));
            assertTrue(session.accept(connection, world, page(current, 1, Observation.UNAVAILABLE)).isOk());
            assertEquals(some(Observation.UNAVAILABLE), session.observationAt(1));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void contextLossAndEveryIdentityTransitionRetireMap() {
        Object connection = new Object();
        Object world = new Object();
        var current = context(connection, world);
        var scope = current.scope();
        var changed = new SurveyPageDelivery.Scope(scope.session(), scope.dimension(), scope.source(),
                new Revision(2), scope.destination(), scope.destinationRevision(), scope.bounds(), scope.axis());
        var dimension = new SurveyPageDelivery.Scope(scope.session(), new NamespacedId("test", "other"),
                scope.source(), scope.sourceRevision(), scope.destination(), scope.destinationRevision(),
                scope.bounds(), scope.axis());
        var feature = new SurveyPageDelivery.Scope(new UUID(0, 99), scope.dimension(), scope.source(),
                scope.sourceRevision(), scope.destination(), scope.destinationRevision(), scope.bounds(), scope.axis());
        var budget = new MemoryBudget(TOTAL);
        try (var session = new ClientSurveySession(budget)) {
            for (var next : List.of(context(new Object(), world), context(connection, new Object()),
                    new ClientSurveySession.Context(connection, world, changed, SURVEY),
                    new ClientSurveySession.Context(connection, world, dimension, SURVEY),
                    new ClientSurveySession.Context(connection, world, feature, SURVEY),
                    new ClientSurveySession.Context(connection, world, scope, new UUID(0, 99)))) {
                assertTrue(session.begin(current).isOk());
                assertTrue(session.accept(connection, world, page(current, 0, Observation.MATCHING)).isOk());
                session.validate(some(next));
                assertTrue(session.progress().isNone());
                assertEquals(0, budget.reservedBytes());
                assertTrue(session.accept(connection, world, page(current, 1, Observation.MATCHING))
                        .isErrAnd(SCOPE::equals));
            }
            assertTrue(session.begin(current).isOk());
            session.validate(none());
            assertEquals(0, budget.reservedBytes());
            assertTrue(session.progress().isNone());
            session.clear();
        }
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void replacementNeverOverlapsAndRefusalDoesNotRestoreStaleEvidence() {
        Object connection = new Object();
        Object world = new Object();
        var current = context(connection, world);
        var replacement = new ClientSurveySession.Context(connection, world, current.scope(), new UUID(0, 9));
        var budget = new MemoryBudget(TOTAL);
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.begin(current).isOk());
            assertTrue(session.accept(connection, world, page(current, 0, Observation.MATCHING)).isOk());
            assertTrue(session.begin(replacement).isOk());
            assertEquals(some(new ClientSurveySession.Progress(TOTAL, 0)), session.progress());
            assertEquals(1, budget.snapshot().activeReservations());
            assertTrue(session.accept(connection, world, page(current, 0, Observation.MATCHING))
                    .isErrAnd(SCOPE::equals));
            assertTrue(session.accept(connection, world, page(replacement, 0, Observation.MATCHING)).isOk());
            var tooLarge = new ClientSurveySession.Context(connection, world, scope(TOTAL + 1), SURVEY);
            assertTrue(session.begin(tooLarge).isErrAnd(error -> error instanceof ClientSurveyMap.MemoryRejected));
            assertTrue(session.progress().isNone());
            assertEquals(0, budget.reservedBytes());
            var invalid = new ClientSurveySession.Context(connection, world,
                    scope(SampleArchiveCodec.MAX_BLOCKS + 1), SURVEY);
            assertTrue(session.begin(invalid).isErrAnd(ClientSurveyMap.Admission.INVALID_BOUNDS::equals));
            assertTrue(session.begin(current).isOk());
            session.close();
            assertTrue(session.progress().isNone());
            assertTrue(session.begin(current).isOk());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void ownerConfinementAndNullContract() throws InterruptedException {
        var current = context(new Object(), new Object());
        var budget = new MemoryBudget(TOTAL);
        assertThrows(NullPointerException.class, () -> new ClientSurveySession(null));
        assertThrows(NullPointerException.class, () -> context(null, current.world()));
        assertThrows(NullPointerException.class, () -> context(current.connection(), null));
        assertThrows(NullPointerException.class, () -> new ClientSurveySession.Context(
                current.connection(), current.world(), null, SURVEY));
        assertThrows(NullPointerException.class, () -> new ClientSurveySession.Context(
                current.connection(), current.world(), current.scope(), null));
        try (var session = new ClientSurveySession(budget)) {
            assertThrows(NullPointerException.class, () -> session.begin(null));
            assertThrows(NullPointerException.class, () -> session.validate(null));
            assertThrows(NullPointerException.class, () -> session.accept(current.connection(), current.world(), null));
            assertTrue(session.begin(current).isOk());
            var failure = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try {
                    session.clear();
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(IllegalStateException.class, failure.get());
            assertEquals(TOTAL, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
