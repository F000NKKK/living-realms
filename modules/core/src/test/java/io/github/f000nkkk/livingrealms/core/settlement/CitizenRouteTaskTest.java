package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenRouteTaskTest {

    private static final BlockPoint START = new BlockPoint(0, 64, 0);
    private static final BlockPoint NEXT = new BlockPoint(1, 64, 0);
    private static final BlockPoint GOAL = new BlockPoint(2, 64, 0);

    @Test
    void commitsOnlyExpectedStepsAndStopsAtGoal() {
        var task = CitizenRouteTask.start(START, GOAL);
        assertFalse(task.arrived());
        assertFalse(task.exhausted());
        assertEquals(CitizenRouteTask.MAX_STEPS, task.remaining());
        assertEquals(CitizenRouteTask.Failure.STALE_POSITION,
                task.advance(NEXT, GOAL).err().toOptional().orElseThrow());
        assertEquals(CitizenRouteTask.Failure.INVALID_STEP,
                task.advance(START, GOAL).err().toOptional().orElseThrow());
        var next = task.advance(START, NEXT).ok().toOptional().orElseThrow();
        assertEquals(START, task.expected());
        assertEquals(NEXT, next.expected());
        assertEquals(GOAL, next.goal());
        assertEquals(CitizenRouteTask.MAX_STEPS - 1, next.remaining());
        var arrived = next.advance(NEXT, GOAL).ok().toOptional().orElseThrow();
        assertTrue(arrived.arrived());
        assertEquals(CitizenRouteTask.Failure.ARRIVED,
                arrived.advance(GOAL, NEXT).err().toOptional().orElseThrow());
    }

    @Test
    void budgetBoundsEvenOscillatingRoutes() {
        var task = CitizenRouteTask.start(START, GOAL);
        for (int i = 0; i < CitizenRouteTask.MAX_STEPS; i++) {
            var next = task.expected().equals(START) ? NEXT : START;
            task = task.advance(task.expected(), next).ok().toOptional().orElseThrow();
        }
        assertTrue(task.exhausted());
        assertFalse(task.arrived());
        assertEquals(CitizenRouteTask.Failure.EXHAUSTED,
                task.advance(START, NEXT).err().toOptional().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new CitizenRouteTask(START, GOAL, -1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenRouteTask(START, GOAL, CitizenRouteTask.MAX_STEPS + 1));
        assertThrows(NullPointerException.class, () -> CitizenRouteTask.start(null, GOAL));
        assertThrows(NullPointerException.class, () -> CitizenRouteTask.start(START, null));
        var active = CitizenRouteTask.start(START, GOAL);
        assertThrows(NullPointerException.class, () -> active.advance(null, NEXT));
        assertThrows(NullPointerException.class, () -> active.advance(START, null));
    }
    @Test
    void terrainMotionDoesNotAdvanceBlockOnlyRoute() {
        var task = CitizenRouteTask.start(START, GOAL);
        var terrain = CitizenStepMotion.onTerrain(new CitizenPosition.Rest(START, 0),
                new CitizenPosition.Rest(NEXT, 512)).ok().toOptional().orElseThrow();
        assertTrue(task.advance(terrain).isErrAnd(CitizenRouteTask.Failure.INVALID_STEP::equals));
        assertEquals(START, task.expected());
        assertEquals(CitizenRouteTask.MAX_STEPS, task.remaining());
        var flat = CitizenStepMotion.between(START, NEXT).ok().toOptional().orElseThrow();
        assertEquals(NEXT, task.advance(flat).ok().toOptional().orElseThrow().expected());
    }

    @Test
    void onlyTypedCommittedRungAdvancesAVerticalRoute() {
        var top = new BlockPoint(0, 65, 0);
        var task = CitizenRouteTask.start(START, top);
        assertTrue(task.advance(START, top).isErrAnd(CitizenRouteTask.Failure.INVALID_STEP::equals));
        var rung = CitizenStepMotion.onScaffold(new CitizenPosition.Rest(START, 0), new CitizenPosition.Rest(top, 0))
                .ok().toOptional().orElseThrow();
        var arrived = task.advance(rung).ok().toOptional().orElseThrow();
        assertTrue(arrived.arrived());
        assertEquals(CitizenRouteTask.MAX_STEPS - 1, arrived.remaining());
    }
}
