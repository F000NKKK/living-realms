package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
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

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ClientSurveyMapTest {

    private static final UUID SESSION = new UUID(0, 1);
    private static final UUID SURVEY = new UUID(0, 2);
    private static final UUID SOURCE = new UUID(0, 3);
    private static final UUID DESTINATION = new UUID(0, 4);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final Revision REVISION = new Revision(1);
    private static final int LIMIT = SampleCaptureService.SURVEY_PAGE_LIMIT;
    private static final List<Observation> ALL = List.of(Observation.MATCHING, Observation.PLACEMENT,
            Observation.CLEARANCE_CONFLICT, Observation.OTHER_MISMATCH, Observation.UNAVAILABLE);

    private static SurveyPageDelivery.Scope scope(UUID session, int total, Axis axis) {
        var min = new BlockPoint(-5, 1, -8);
        var max = new BlockPoint(min.x() + (axis == Axis.X ? total - 1 : 0), min.y(),
                min.z() + (axis == Axis.Z ? total - 1 : 0));
        return new SurveyPageDelivery.Scope(session, WORLD, SOURCE, REVISION, DESTINATION, REVISION,
                new Cuboid(min, max), axis);
    }

    private static ClientSurveyMap create(SurveyPageDelivery.Scope scope, MemoryBudget budget) {
        return ClientSurveyMap.create(scope, SURVEY, budget).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SurveyPageDelivery page(SurveyPageDelivery.Scope scope, UUID survey, int total, int start,
            List<Observation> values) {
        return new SurveyPageDelivery(scope, new SurveyPageCodec.Page(survey, total, start, values));
    }

    @Test
    void exactReservationAndSequentialPagesForBothAxes() {
        int total = LIMIT + ALL.size();
        for (var axis : Axis.values()) {
            var scope = scope(SESSION, total, axis);
            var budget = new MemoryBudget(total);
            try (var map = create(scope, budget)) {
                assertEquals(total, budget.reservedBytes());
                assertEquals(1, budget.snapshot().activeReservations());
                assertEquals(total, map.cellCount());
                assertEquals(0, map.committedCells());
                assertFalse(map.isComplete());
                assertTrue(map.observationAt(0).isNone());
                assertTrue(map.observationAt(total - 1).isNone());
                assertThrows(IndexOutOfBoundsException.class, () -> map.observationAt(-1));
                assertThrows(IndexOutOfBoundsException.class, () -> map.observationAt(total));
                var first = page(scope, SURVEY, total, 0, Collections.nCopies(LIMIT, Observation.UNAVAILABLE));
                var last = page(scope, SURVEY, total, LIMIT, ALL);
                assertTrue(map.accept(last).isErrAnd(ClientSurveyMap.Admission.ORDER::equals));
                assertEquals(0, map.committedCells());
                assertTrue(map.accept(first).isOk());
                assertEquals(LIMIT, map.committedCells());
                assertEquals(some(Observation.UNAVAILABLE), map.observationAt(LIMIT - 1));
                assertTrue(map.observationAt(LIMIT).isNone());
                assertFalse(map.isComplete());
                assertTrue(map.accept(first).isErrAnd(ClientSurveyMap.Admission.ORDER::equals));
                assertTrue(map.accept(last).isOk());
                assertTrue(map.isComplete());
                assertEquals(total, map.committedCells());
                for (int i = 0; i < ALL.size(); i++) {
                    assertEquals(some(ALL.get(i)), map.observationAt(LIMIT + i));
                }
                assertTrue(map.accept(last).isErrAnd(ClientSurveyMap.Admission.ORDER::equals));
                assertEquals(total, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
            assertEquals(0, budget.snapshot().activeReservations());
        }
    }

    @Test
    void wrongScopeAndMalformedPagesDoNotPublishAnyCells() {
        var scope = scope(SESSION, 5, Axis.X);
        var budget = new MemoryBudget(5);
        try (var map = create(scope, budget)) {
            assertTrue(map.accept(page(scope(new UUID(0, 99), 5, Axis.X), SURVEY, 5, 0, ALL))
                    .isErrAnd(ClientSurveyMap.Admission.SCOPE::equals));
            assertTrue(map.accept(page(scope, new UUID(0, 99), 5, 0, ALL))
                    .isErrAnd(ClientSurveyMap.Admission.SCOPE::equals));
            assertTrue(map.accept(page(scope, SURVEY, 6, 0, ALL))
                    .isErrAnd(ClientSurveyMap.Admission.RANGE::equals));
            assertTrue(map.accept(page(scope, SURVEY, 5, -1, ALL))
                    .isErrAnd(ClientSurveyMap.Admission.RANGE::equals));
            assertTrue(map.accept(page(scope, SURVEY, 5, 0, List.of()))
                    .isErrAnd(ClientSurveyMap.Admission.RANGE::equals));
            assertTrue(map.accept(page(scope, SURVEY, 5, 1, ALL))
                    .isErrAnd(ClientSurveyMap.Admission.RANGE::equals));
            assertEquals(0, map.committedCells());
            assertTrue(map.observationAt(0).isNone());
            assertThrows(NullPointerException.class, () -> map.accept(null));
            assertTrue(map.accept(page(scope, SURVEY, 5, 0, ALL)).isOk());
            assertTrue(map.isComplete());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void admissionRefusesExcessVolumeAndInsufficientBudget() {
        var budget = new MemoryBudget(4);
        var scope = scope(SESSION, 5, Axis.X);
        assertTrue(ClientSurveyMap.create(scope, SURVEY, budget)
                .isErrAnd(error -> error instanceof ClientSurveyMap.MemoryRejected));
        assertEquals(0, budget.reservedBytes());
        assertTrue(ClientSurveyMap.create(scope(SESSION, SampleArchiveCodec.MAX_BLOCKS + 1, Axis.Z), SURVEY, budget)
                .isErrAnd(ClientSurveyMap.Admission.INVALID_BOUNDS::equals));
        assertThrows(NullPointerException.class, () -> ClientSurveyMap.create(null, SURVEY, budget));
        assertThrows(NullPointerException.class, () -> ClientSurveyMap.create(scope, null, budget));
        assertThrows(NullPointerException.class, () -> ClientSurveyMap.create(scope, SURVEY, null));
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void cancellationReleasesPartialStorageAndOwnerIsEnforced() throws InterruptedException {
        var scope = scope(SESSION, 5, Axis.X);
        var budget = new MemoryBudget(5);
        var first = page(scope, SURVEY, 5, 0, List.of(Observation.MATCHING));
        var map = create(scope, budget);
        try (map) {
            assertTrue(map.accept(first).isOk());
            var failure = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try {
                    map.accept(first);
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(WrongThreadException.class, failure.get());
            assertEquals(1, map.committedCells());
            map.close();
            assertThrows(IllegalStateException.class, map::cellCount);
            assertThrows(IllegalStateException.class, map::committedCells);
            assertThrows(IllegalStateException.class, map::isComplete);
            assertThrows(IllegalStateException.class, () -> map.observationAt(0));
            assertThrows(IllegalStateException.class, () -> map.accept(first));
            assertEquals(0, budget.reservedBytes());
        }
        assertEquals(0, budget.snapshot().activeReservations());
    }
}
