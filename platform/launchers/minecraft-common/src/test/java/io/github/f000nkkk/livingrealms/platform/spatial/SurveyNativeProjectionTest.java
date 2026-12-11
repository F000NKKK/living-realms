package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyNativeProjectionTest {

    private static final UUID ID = new UUID(0, 1);
    private static final Revision REV = new Revision(1);
    private static final int LIMIT = SurveyRenderInstances.BATCH_LIMIT;

    private record Box(int x, int y, int z, int color) {}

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
        var page = new SurveyPageCodec.Page(ID, (int) context.scope().bounds().volume(), start, values);
        assertTrue(session.accept(context.connection(), context.world(),
                new SurveyPageDelivery(context.scope(), page)).isOk());
    }

    @Test
    void appendsOnlyNewNativeValuesAndReusesIdentity() {
        int total = LIMIT + 2;
        var context = context(total);
        var view = context.scope().bounds();
        var calls = new AtomicInteger();
        var projection = new SurveyNativeProjection<Box>((x, y, z, color) -> {
            calls.incrementAndGet();
            return new Box(x, y, z, color);
        });
        var budget = new MemoryBudget(14L * total);
        try (var session = new ClientSurveySession(budget)) {
            assertTrue(session.renderGeneration().isNone());
            assertTrue(session.begin(context).isOk());
            projection.prepare(session, view);
            var identity = session.renderGeneration();
            assertTrue(identity.isSome());
            assertEquals(0, projection.size());
            assertFalse(projection.anyMatch(box -> true));
            assertThrows(NullPointerException.class, () -> projection.anyMatch(null));
            accept(session, context, 0, Collections.nCopies(LIMIT, Observation.PLACEMENT));
            projection.prepare(session, view);
            assertEquals(LIMIT, projection.size());
            assertEquals(LIMIT, calls.get());
            var first = projection.get(0);
            assertEquals(new Box(0, -2, 3, SurveyRenderInstances.PLACEMENT_ARGB), first);
            assertTrue(projection.anyMatch(first::equals));
            assertFalse(projection.anyMatch(new Box(0, -2, 3, SurveyRenderInstances.CLEARANCE_ARGB)::equals));
            assertFalse(projection.anyMatch(new Box(total - 1, -2, 3, SurveyRenderInstances.UNAVAILABLE_ARGB)::equals));
            accept(session, context, LIMIT, List.of(Observation.MATCHING, Observation.UNAVAILABLE));
            projection.prepare(session, view);
            assertEquals(LIMIT + 1, calls.get());
            assertEquals(LIMIT + 1, projection.size());
            assertSame(first, projection.get(0));
            assertEquals(new Box(total - 1, -2, 3, SurveyRenderInstances.UNAVAILABLE_ARGB),
                    projection.get(LIMIT));
            projection.prepare(session, view);
            assertEquals(LIMIT + 1, calls.get());
            assertEquals(identity, session.renderGeneration());
            projection.clear();
            assertEquals(0, projection.size());
            assertFalse(projection.anyMatch(first::equals));
            projection.prepare(session, view);
            assertEquals(LIMIT, projection.size());
            projection.prepare(session, view);
            assertEquals(LIMIT + 1, projection.size());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void sameSizeViewAndSessionChangesNeverReuseStaleNativeValues() {
        var context = context(2);
        try (var session = new ClientSurveySession(new MemoryBudget(28))) {
            var projection = new SurveyNativeProjection<Box>(Box::new);
            assertTrue(session.begin(context).isOk());
            accept(session, context, 0, List.of(Observation.PLACEMENT, Observation.CLEARANCE_CONFLICT));
            projection.prepare(session, bounds(0, 0));
            var identity = session.renderGeneration();
            var first = projection.get(0);
            projection.prepare(session, bounds(1, 1));
            assertNotEquals(identity, session.renderGeneration());
            assertEquals(1, projection.size());
            assertNotSame(first, projection.get(0));
            assertEquals(new Box(1, -2, 3, SurveyRenderInstances.CLEARANCE_ARGB), projection.get(0));
            var replacement = context(2);
            assertTrue(session.begin(replacement).isOk());
            accept(session, replacement, 0, List.of(Observation.OTHER_MISMATCH, Observation.MATCHING));
            projection.prepare(session, bounds(0, 0));
            assertEquals(new Box(0, -2, 3, SurveyRenderInstances.OTHER_ARGB), projection.get(0));
            session.clear();
            projection.prepare(session, bounds(0, 0));
            assertEquals(0, projection.size());
            assertTrue(session.renderGeneration().isNone());
        }
    }

    @Test
    void retainedWindowAvoidsNativeRebuildWhileExactSubmissionChanges() {
        var context = context(40);
        var view = new SurveyViewWindow();
        var calls = new AtomicInteger();
        var projection = new SurveyNativeProjection<Box>((x, y, z, color) -> {
            calls.incrementAndGet();
            return new Box(x, y, z, color);
        });
        try (var session = new ClientSurveySession(new MemoryBudget(14L * 40))) {
            assertTrue(session.begin(context).isOk());
            accept(session, context, 0, Collections.nCopies(40, Observation.PLACEMENT));
            var first = view.update(new BlockPoint(0, 0, 0));
            projection.prepare(session, first.retained());
            assertEquals(21, projection.size());
            assertEquals(21, calls.get());
            var original = projection.get(0);
            var identity = session.renderGeneration();
            assertFalse(first.includes(20, -2, 3));
            var moved = view.update(new BlockPoint(4, 0, 0));
            assertTrue(moved.includes(20, -2, 3));
            projection.prepare(session, moved.retained());
            assertEquals(21, calls.get());
            assertSame(original, projection.get(0));
            assertEquals(identity, session.renderGeneration());
            var shifted = view.update(new BlockPoint(5, 0, 0));
            projection.prepare(session, shifted.retained());
            assertEquals(26, projection.size());
            assertEquals(47, calls.get());
            assertNotSame(original, projection.get(0));
            assertNotEquals(identity, session.renderGeneration());
        }
    }

    @Test
    void admissionFailureAndFactoryFailureDoNotPublishPartialNativeBatch() {
        var context = context(2);
        var view = context.scope().bounds();
        var calls = new AtomicInteger();
        var projection = new SurveyNativeProjection<Box>((x, y, z, color) -> {
            if (calls.incrementAndGet() == 2) {
                return null;
            }
            return new Box(x, y, z, color);
        });
        assertThrows(NullPointerException.class, () -> new SurveyNativeProjection<Box>(null));
        var budget = new MemoryBudget(28);
        try (var session = new ClientSurveySession(budget)) {
            assertThrows(NullPointerException.class, () -> projection.prepare(null, view));
            assertThrows(NullPointerException.class, () -> projection.prepare(session, null));
            assertTrue(session.begin(context).isOk());
            accept(session, context, 0, List.of(Observation.PLACEMENT, Observation.UNAVAILABLE));
            try (var pressure = budget.reserve(1).unwrapOrElse(error -> { throw new AssertionError(error); })) {
                projection.prepare(session, view);
                assertEquals(0, projection.size());
                assertEquals(0, calls.get());
            }
            assertThrows(NullPointerException.class, () -> projection.prepare(session, view));
            assertEquals(0, projection.size());
            projection.prepare(session, view);
            assertEquals(2, projection.size());
            assertEquals(4, calls.get());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
