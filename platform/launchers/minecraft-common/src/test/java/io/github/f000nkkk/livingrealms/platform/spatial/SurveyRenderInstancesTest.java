package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Arrays;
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

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static org.junit.jupiter.api.Assertions.*;

final class SurveyRenderInstancesTest {

    private static final UUID ID = new UUID(0, 1);
    private static final Revision REV = new Revision(1);
    private static final int STRIDE = SurveyRenderInstances.INTS_PER_INSTANCE;
    private static final int LIMIT = SurveyRenderInstances.BATCH_LIMIT;
    private static final int SENTINEL = 123456;

    private static ClientSurveySession.Context context(int total) {
        return new ClientSurveySession.Context(new Object(), new Object(),
                new SurveyPageDelivery.Scope(ID, new NamespacedId("test", "world"), ID, REV, ID, REV,
                        new Cuboid(new BlockPoint(-5, -2, 3), new BlockPoint(-5 + total - 1, -2, 3)), Axis.X), ID);
    }

    private static void populate(ClientSurveySession session, ClientSurveySession.Context context,
            List<Observation> values) {
        assertTrue(session.begin(context).isOk());
        var page = new SurveyPageCodec.Page(ID, values.size(), 0, values);
        assertTrue(session.accept(context.connection(), context.world(),
                new SurveyPageDelivery(context.scope(), page)).isOk());
        int scanned = 0;
        while (scanned < values.size()) {
            scanned = session.advanceCache(context.scope().bounds())
                    .unwrapOrElse(error -> { throw new AssertionError(error); }).scanned();
        }
    }

    private static SurveyRenderInstances.Batch copy(ClientSurveySession session, int start, int[] target) {
        return session.copyRenderInstances(start, target).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void exactPrimitiveCoordinatesColorsAndBufferReuse() {
        var context = context(5);
        var budget = new MemoryBudget(70);
        try (var session = new ClientSurveySession(budget)) {
            populate(session, context, List.of(Observation.PLACEMENT, Observation.MATCHING,
                    Observation.CLEARANCE_CONFLICT, Observation.OTHER_MISMATCH, Observation.UNAVAILABLE));
            int[] target = new int[4 * STRIDE + 1];
            Arrays.fill(target, SENTINEL);
            assertEquals(new SurveyRenderInstances.Batch(0, 4, 4), copy(session, 0, target));
            assertArrayEquals(new int[] {
                    -5, -2, 3, 0xff70ff36,
                    -3, -2, 3, 0xffff4040,
                    -2, -2, 3, 0xffff963c,
                    -1, -2, 3, 0xffa0a0a0, SENTINEL
            }, target);
            Arrays.fill(target, SENTINEL);
            assertEquals(new SurveyRenderInstances.Batch(3, 4, 4), copy(session, 3, target));
            assertArrayEquals(new int[] {-1, -2, 3, 0xffa0a0a0}, Arrays.copyOf(target, STRIDE));
            for (int i = STRIDE; i < target.length; i++) {
                assertEquals(SENTINEL, target[i]);
            }
            assertEquals(0, SurveyRenderInstances.argb(Observation.MATCHING));
            assertEquals(new SurveyRenderInstances.Batch(4, 4, 4), copy(session, 4, target));
            assertEquals(70, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void copyCapsOutputAndRespectsCallerCapacity() {
        int total = LIMIT + 2;
        var context = context(total);
        try (var session = new ClientSurveySession(new MemoryBudget(14L * total))) {
            populate(session, context, Collections.nCopies(total, Observation.PLACEMENT));
            int[] target = new int[(LIMIT + 1) * STRIDE];
            Arrays.fill(target, SENTINEL);
            assertEquals(new SurveyRenderInstances.Batch(0, LIMIT, total), copy(session, 0, target));
            assertEquals(-5 + LIMIT - 1, target[(LIMIT - 1) * STRIDE]);
            assertEquals(SENTINEL, target[LIMIT * STRIDE]);
            int[] one = new int[STRIDE + 1];
            assertEquals(new SurveyRenderInstances.Batch(LIMIT, LIMIT + 1, total), copy(session, LIMIT, one));
            assertEquals(-5 + LIMIT, one[0]);
            assertEquals(new SurveyRenderInstances.Batch(LIMIT + 1, total, total), copy(session, LIMIT + 1, one));
            assertEquals(-5 + LIMIT + 1, one[0]);
        }
    }

    @Test
    void refusalDoesNotWriteAndViewOrSessionChangesHideOldInstances() {
        var context = context(2);
        var budget = new MemoryBudget(28);
        try (var session = new ClientSurveySession(budget)) {
            int[] target = new int[STRIDE];
            Arrays.fill(target, SENTINEL);
            assertTrue(session.copyRenderInstances(0, target).isErrAnd(SurveyRenderInstances.Error.NO_CACHE::equals));
            assertThrows(NullPointerException.class, () -> session.copyRenderInstances(0, null));
            populate(session, context, List.of(Observation.PLACEMENT, Observation.UNAVAILABLE));
            assertTrue(session.copyRenderInstances(-1, target).isErrAnd(SurveyRenderInstances.Error.CURSOR::equals));
            assertTrue(session.copyRenderInstances(3, target).isErrAnd(SurveyRenderInstances.Error.CURSOR::equals));
            assertTrue(session.copyRenderInstances(0, new int[STRIDE - 1]).isErrAnd(SurveyRenderInstances.Error.BUFFER::equals));
            for (int value : target) {
                assertEquals(SENTINEL, value);
            }
            var far = new BlockPoint(100, 100, 100);
            assertTrue(session.advanceCache(new Cuboid(far, far)).isOk());
            assertEquals(new SurveyRenderInstances.Batch(0, 0, 0), copy(session, 0, target));
            for (int value : target) {
                assertEquals(SENTINEL, value);
            }
            session.validate(none());
            assertTrue(session.copyRenderInstances(0, target).isErrAnd(SurveyRenderInstances.Error.NO_CACHE::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
