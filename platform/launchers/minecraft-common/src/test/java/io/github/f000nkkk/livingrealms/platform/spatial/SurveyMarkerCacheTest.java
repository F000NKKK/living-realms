package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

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

final class SurveyMarkerCacheTest {

    private static final UUID ID = new UUID(0, 1);
    private static final Revision REV = new Revision(1);
    private static final int BYTES = SurveyMarkerCache.BYTES_PER_MARKER;
    private static final int PAGE = SampleCaptureService.SURVEY_PAGE_LIMIT;

    private static Cuboid bounds(int first, int last) {
        return new Cuboid(new BlockPoint(first, -2, 3), new BlockPoint(last, -2, 3));
    }

    private static ClientSurveySession.Context context(int total) {
        return new ClientSurveySession.Context(new Object(), new Object(),
                new SurveyPageDelivery.Scope(ID, new NamespacedId("test", "world"), ID, REV, ID, REV,
                        bounds(0, total - 1), Axis.X), ID);
    }

    private static void accept(ClientSurveySession session, ClientSurveySession.Context context,
            int start, List<Observation> values) {
        var page = new SurveyPageCodec.Page(context.surveyId(), (int) context.scope().bounds().volume(), start, values);
        assertTrue(session.accept(context.connection(), context.world(),
                new SurveyPageDelivery(context.scope(), page)).isOk());
    }

    private static ClientSurveySession.CacheProgress advance(ClientSurveySession session, Cuboid view) {
        return session.advanceCache(view).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void lazyExactReservationAndIncrementalAppendWithoutDuplicateMarkers() {
        int total = PAGE + 3;
        var context = context(total);
        var view = context.scope().bounds();
        var budget = new MemoryBudget((long) total * (BYTES + 1));
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.begin(context).isOk());
            assertEquals(total, budget.reservedBytes());
            assertTrue(session.cachedMarkerAt(0).isNone());
            assertEquals(new ClientSurveySession.CacheProgress(0, 0, total, 0), advance(session, view));
            assertEquals((long) total * 14, budget.reservedBytes());
            assertEquals(2, budget.snapshot().activeReservations());
            accept(session, context, 0, Collections.nCopies(PAGE, Observation.UNAVAILABLE));
            for (int cursor = SurveyProjection.MARKER_LIMIT; cursor <= PAGE; cursor += SurveyProjection.MARKER_LIMIT) {
                assertEquals(new ClientSurveySession.CacheProgress(cursor, PAGE, total, cursor), advance(session, view));
                assertEquals(some(new SurveyProjection.Marker(new BlockPoint(cursor - 1, -2, 3),
                        Observation.UNAVAILABLE)), session.cachedMarkerAt(cursor - 1));
                assertTrue(session.cachedMarkerAt(cursor).isNone());
            }
            assertEquals(new ClientSurveySession.CacheProgress(PAGE, PAGE, total, PAGE), advance(session, view));
            accept(session, context, PAGE, List.of(Observation.PLACEMENT, Observation.MATCHING, Observation.OTHER_MISMATCH));
            var complete = new ClientSurveySession.CacheProgress(total, total, total, PAGE + 2);
            assertEquals(complete, advance(session, view));
            assertEquals(complete, advance(session, view));
            assertEquals(some(new SurveyProjection.Marker(new BlockPoint(PAGE, -2, 3),
                    Observation.PLACEMENT)), session.cachedMarkerAt(PAGE));
            assertEquals(some(new SurveyProjection.Marker(new BlockPoint(PAGE + 2, -2, 3),
                    Observation.OTHER_MISMATCH)), session.cachedMarkerAt(PAGE + 1));
            assertTrue(session.cachedMarkerAt(-1).isNone());
            assertTrue(session.cachedMarkerAt(PAGE + 2).isNone());
            assertEquals((long) total * 14, budget.peakBytes());
        }
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void viewChangeRebuildsInPlaceAndContextChangeReleasesBothReservations() {
        var context = context(5);
        var view = context.scope().bounds();
        var budget = new MemoryBudget(5L * (BYTES + 1));
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.begin(context).isOk());
            accept(session, context, 0, List.of(Observation.PLACEMENT, Observation.MATCHING,
                    Observation.CLEARANCE_CONFLICT, Observation.OTHER_MISMATCH, Observation.UNAVAILABLE));
            assertEquals(new ClientSurveySession.CacheProgress(5, 5, 5, 4), advance(session, view));
            assertEquals(new ClientSurveySession.CacheProgress(5, 5, 5, 1), advance(session, bounds(2, 2)));
            assertEquals(some(new SurveyProjection.Marker(new BlockPoint(2, -2, 3),
                    Observation.CLEARANCE_CONFLICT)), session.cachedMarkerAt(0));
            assertTrue(session.cachedMarkerAt(1).isNone());
            assertEquals(new ClientSurveySession.CacheProgress(5, 5, 5, 0), advance(session, bounds(6, 8)));
            assertTrue(session.cachedMarkerAt(0).isNone());
            assertEquals(new ClientSurveySession.CacheProgress(5, 5, 5, 4), advance(session, view));
            assertEquals(70, budget.reservedBytes());
            assertTrue(session.begin(context).isOk());
            assertEquals(new ClientSurveySession.CacheProgress(5, 5, 5, 4), advance(session, view));
            var replacement = context(5);
            assertTrue(session.begin(replacement).isOk());
            assertEquals(5, budget.reservedBytes());
            assertTrue(session.cachedMarkerAt(0).isNone());
            assertEquals(new ClientSurveySession.CacheProgress(0, 0, 5, 0), advance(session, view));
            session.validate(none());
            assertEquals(0, budget.reservedBytes());
            assertTrue(session.cachedMarkerAt(0).isNone());
            assertTrue(session.advanceCache(view).isErrAnd(ClientSurveySession.CacheAdmission.NO_ACTIVE_SURVEY::equals));
        }
    }

    @Test
    void cacheBudgetRefusalLeavesMapUsableAndCanRetry() {
        var context = context(2);
        var view = context.scope().bounds();
        var budget = new MemoryBudget(2L * (BYTES + 1));
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.advanceCache(view).isErrAnd(ClientSurveySession.CacheAdmission.NO_ACTIVE_SURVEY::equals));
            assertThrows(NullPointerException.class, () -> session.advanceCache(null));
            assertTrue(session.begin(context).isOk());
            accept(session, context, 0, List.of(Observation.PLACEMENT, Observation.MATCHING));
            try (var pressure = budget.reserve(1).unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertTrue(session.advanceCache(view).isErrAnd(error ->
                        error instanceof ClientSurveySession.CacheMemoryRejected));
                assertEquals(3, budget.reservedBytes());
                assertTrue(session.cachedMarkerAt(0).isNone());
                assertEquals(some(Observation.PLACEMENT), session.observationAt(0));
            }
            assertEquals(new ClientSurveySession.CacheProgress(2, 2, 2, 1), advance(session, view));
            assertEquals(28, budget.reservedBytes());
            session.clear();
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void maximumVolumeFitsEveryMarkerWithoutTruncation() {
        int total = SampleArchiveCodec.MAX_BLOCKS;
        var context = context(total);
        var view = context.scope().bounds();
        var budget = new MemoryBudget((long) total * (BYTES + 1));
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.begin(context).isOk());
            for (int start = 0; start < total; start += PAGE) {
                accept(session, context, start, Collections.nCopies(Math.min(PAGE, total - start), Observation.CLEARANCE_CONFLICT));
            }
            int cursor = 0;
            while (cursor < total) {
                var progress = advance(session, view);
                assertEquals(Math.min(total, cursor + SurveyProjection.MARKER_LIMIT), progress.scanned());
                cursor = progress.scanned();
                assertEquals(cursor, progress.markers());
            }
            assertEquals(some(new SurveyProjection.Marker(view.max(), Observation.CLEARANCE_CONFLICT)),
                    session.cachedMarkerAt(total - 1));
            assertTrue(session.cachedMarkerAt(total).isNone());
            assertEquals(57344, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
