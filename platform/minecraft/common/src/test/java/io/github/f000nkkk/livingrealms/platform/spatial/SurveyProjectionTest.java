package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyProjectionTest {

    private static final UUID ID = new UUID(0, 1);
    private static final Revision REV = new Revision(1);
    private static final int PAGE = SampleCaptureService.SURVEY_PAGE_LIMIT;

    private static Cuboid box(int x, int y, int z, int maxX, int maxY, int maxZ) {
        return new Cuboid(new BlockPoint(x, y, z), new BlockPoint(maxX, maxY, maxZ));
    }

    private static ClientSurveySession.Context context(Cuboid bounds, Axis axis) {
        return new ClientSurveySession.Context(new Object(), new Object(),
                new SurveyPageDelivery.Scope(ID, new NamespacedId("test", "world"), ID, REV, ID, REV, bounds, axis), ID);
    }

    private static void accept(ClientSurveySession session, ClientSurveySession.Context context,
            int start, List<Observation> values) {
        var page = new SurveyPageCodec.Page(ID, (int) context.scope().bounds().volume(), start, values);
        assertTrue(session.accept(context.connection(), context.world(),
                new SurveyPageDelivery(context.scope(), page)).isOk());
    }

    private static SurveyProjection.Batch project(ClientSurveySession session, int start, Cuboid visible) {
        return session.project(start, visible).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void bothAxesUseLongitudinalTransverseVerticalOrder() {
        for (var axis : Axis.values()) {
            boolean x = axis == Axis.X;
            var bounds = box(-8, -4, -6, -8 + (x ? 2 : 1), -3, -6 + (x ? 1 : 2));
            var context = context(bounds, axis);
            var budget = new MemoryBudget(12);
            try (var session = new ClientSurveySession(budget)) {
                assertTrue(session.begin(context).isOk());
                var values = new ArrayList<Observation>();
                var expected = new ArrayList<SurveyProjection.Marker>();
                var categories = Observation.values();
                int index = 0;
                for (int v = 0; v < 2; v++) {
                    for (int t = 0; t < 2; t++) {
                        for (int l = 0; l < 3; l++) {
                            var observation = categories[index++ % categories.length];
                            values.add(observation);
                            if (observation != Observation.MATCHING) {
                                expected.add(new SurveyProjection.Marker(
                                        new BlockPoint(-8 + (x ? l : t), -4 + v, -6 + (x ? t : l)), observation));
                            }
                        }
                    }
                }
                accept(session, context, 0, values);
                var result = project(session, 0, bounds);
                assertEquals(new SurveyProjection.Batch(0, 12, 12, expected), result);
                assertThrows(UnsupportedOperationException.class, () -> result.markers().clear());
                assertEquals(new SurveyProjection.Batch(12, 12, 12, List.of()), project(session, 12, bounds));
                assertEquals(12, budget.reservedBytes());
                for (var marker : expected) {
                    var point = marker.position();
                    var single = new Cuboid(point, point);
                    assertEquals(List.of(marker), project(session, 0, single).markers());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void boundedScanAndMarkerContinuationNeverSkipCells() {
        int total = PAGE + 3;
        var bounds = box(0, 0, 0, total - 1, 0, 0);
        var context = context(bounds, Axis.X);
        var budget = new MemoryBudget(total);
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.begin(context).isOk());
            assertEquals(new SurveyProjection.Batch(0, 0, 0, List.of()), project(session, 0, bounds));
            accept(session, context, 0, Collections.nCopies(PAGE, Observation.UNAVAILABLE));
            int cursor = 0;
            while (cursor < PAGE) {
                var batch = project(session, cursor, bounds);
                assertEquals(cursor, batch.start());
                assertEquals(cursor + SurveyProjection.MARKER_LIMIT, batch.next());
                assertEquals(PAGE, batch.committed());
                assertEquals(SurveyProjection.MARKER_LIMIT, batch.markers().size());
                for (int i = 0; i < batch.markers().size(); i++) {
                    assertEquals(new SurveyProjection.Marker(new BlockPoint(cursor + i, 0, 0),
                            Observation.UNAVAILABLE), batch.markers().get(i));
                }
                cursor = batch.next();
            }
            assertEquals(new SurveyProjection.Batch(PAGE, PAGE, PAGE, List.of()), project(session, PAGE, bounds));
            accept(session, context, PAGE, List.of(Observation.PLACEMENT, Observation.MATCHING, Observation.OTHER_MISMATCH));
            var filtered = project(session, 0, box(-4, 0, 0, -1, 0, 0));
            assertEquals(new SurveyProjection.Batch(0, SurveyProjection.SCAN_LIMIT, total, List.of()), filtered);
            var last = project(session, filtered.next(), bounds);
            assertEquals(new SurveyProjection.Batch(PAGE, total, total, List.of(
                    new SurveyProjection.Marker(new BlockPoint(PAGE, 0, 0), Observation.PLACEMENT),
                    new SurveyProjection.Marker(new BlockPoint(PAGE + 2, 0, 0), Observation.OTHER_MISMATCH))), last);
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void invalidCursorInactiveAndExtremeCoordinates() {
        var bounds = box(Integer.MAX_VALUE - 1, Integer.MIN_VALUE, Integer.MAX_VALUE,
                Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        var context = context(bounds, Axis.X);
        try (var session = new ClientSurveySession(new MemoryBudget(2))) {
            assertTrue(session.project(0, bounds).isErrAnd(SurveyProjection.Error.NO_ACTIVE_SURVEY::equals));
            assertTrue(session.begin(context).isOk());
            assertTrue(session.project(-1, bounds).isErrAnd(SurveyProjection.Error.INVALID_CURSOR::equals));
            assertTrue(session.project(1, bounds).isErrAnd(SurveyProjection.Error.INVALID_CURSOR::equals));
            assertThrows(NullPointerException.class, () -> session.project(0, null));
            accept(session, context, 0, List.of(Observation.CLEARANCE_CONFLICT, Observation.UNAVAILABLE));
            assertEquals(List.of(new SurveyProjection.Marker(bounds.min(), Observation.CLEARANCE_CONFLICT),
                    new SurveyProjection.Marker(bounds.max(), Observation.UNAVAILABLE)), project(session, 0, bounds).markers());
            assertTrue(session.project(3, bounds).isErrAnd(SurveyProjection.Error.INVALID_CURSOR::equals));
            session.clear();
            assertTrue(session.project(0, bounds).isErrAnd(SurveyProjection.Error.NO_ACTIVE_SURVEY::equals));
        }
    }
}
