package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenRouteTaskTest {

    private static final BlockPoint START = new BlockPoint(0, 64, 0);
    private static final BlockPoint NEXT = new BlockPoint(1, 64, 0);
    private static final BlockPoint GOAL = new BlockPoint(2, 64, 0);

    @Test
    void acceptsAPathAtTheRemainingBudgetButNotAnOverlongDetour() {
        var task = new CitizenRouteTask(START, GOAL, 4);
        assertTrue(task.fits(new CitizenPathSearch.Route(NEXT, 4)));
        assertFalse(task.fits(new CitizenPathSearch.Route(NEXT, 5)));
        assertEquals(4, task.remaining());
    }

    @Test
    void transientRouteFailuresUseAnIndependentDelayAndKeepProgress() {
        var first = new UUID(0, 1);
        var second = new UUID(0, 2);
        for (var failure : new CitizenPathSearch.Failure[]{CitizenPathSearch.Failure.NO_PATH,
                CitizenPathSearch.Failure.INCOMPLETE, CitizenPathSearch.Failure.MEMORY_REFUSED}) {
            assertEquals(9, CitizenRouteTask.retryDelay(failure, first));
            assertEquals(10, CitizenRouteTask.retryDelay(failure, second));
        }
        assertEquals(0, CitizenRouteTask.retryDelay(CitizenPathSearch.Failure.OUTSIDE_WINDOW, first));
        var midway = CitizenRouteTask.start(START, GOAL).advance(START, NEXT).ok().toOptional().orElseThrow();
        var territory = new io.github.f000nkkk.livingrealms.core.spatial.Cuboid(
                new BlockPoint(-4, 60, -4), new BlockPoint(4, 68, 4));
        var memory = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        var blocked = CitizenPathSearch.find(territory, midway.expected(), midway.goal(), memory,
                (from, to) -> CitizenPathSearch.Edge.BLOCKED).err().toOptional().orElseThrow();
        assertEquals(9, CitizenRouteTask.retryDelay(blocked, first));
        assertEquals(CitizenRouteTask.MAX_STEPS - 1, midway.remaining());
        var clear = CitizenPathSearch.find(territory, midway.expected(), midway.goal(), memory,
                (from, to) -> to.equals(GOAL) ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                .ok().toOptional().orElseThrow();
        var resumed = midway.advance(midway.expected(), clear.next()).ok().toOptional().orElseThrow();
        assertTrue(resumed.arrived());
        assertEquals(CitizenRouteTask.MAX_STEPS - 2, resumed.remaining());
    }

    @Test
    void retriesAnUncommittedStepWithoutResettingOrSpendingTheRemainingRoute() {
        var citizen = new UUID(0, 1);
        var task = CitizenRouteTask.start(START, GOAL).advance(START, NEXT).ok().toOptional().orElseThrow();
        assertEquals(9, task.retryDelayAfterUncommittedStep(NEXT, citizen));
        assertEquals(10, task.retryDelayAfterUncommittedStep(NEXT, new UUID(0, 2)));
        assertEquals(0, task.retryDelayAfterUncommittedStep(START, citizen));
        assertEquals(NEXT, task.expected());
        assertEquals(GOAL, task.goal());
        assertEquals(CitizenRouteTask.MAX_STEPS - 1, task.remaining());

        var completed = task.advance(NEXT, GOAL).ok().toOptional().orElseThrow();
        assertEquals(0, completed.retryDelayAfterUncommittedStep(GOAL, citizen));
        assertEquals(CitizenRouteTask.MAX_STEPS - 2, completed.remaining());
        assertEquals(0, new CitizenRouteTask(NEXT, GOAL, 0).retryDelayAfterUncommittedStep(NEXT, citizen));
    }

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
