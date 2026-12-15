package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenStepMotionTest {

    @Test
    void horizontalSamplesAreExactMonotoneAndIndependentOfCallOrder() {
        var start = new BlockPoint(-4, 64, 9);
        for (var end : List.of(new BlockPoint(-3, 64, 9), new BlockPoint(-5, 64, 9),
                new BlockPoint(-4, 64, 10), new BlockPoint(-4, 64, 8))) {
            var motion = CitizenStepMotion.between(start, end).ok().toOptional().orElseThrow();
            assertEquals(start, motion.start());
            assertEquals(end, motion.end());
            for (int tick = CitizenStepMotion.TICKS; tick >= 0; tick--) {
                var sample = motion.sample(tick).ok().toOptional().orElseThrow();
                assertEquals(start.x() + 0.5 + (end.x() - start.x()) * ((double) tick / CitizenStepMotion.TICKS), sample.x());
                assertEquals(64.0, sample.y());
                assertEquals(start.z() + 0.5 + (end.z() - start.z()) * ((double) tick / CitizenStepMotion.TICKS), sample.z());
                assertEquals(tick == CitizenStepMotion.TICKS, sample.arrived());
            }
            assertTrue(motion.sample(-1).isErrAnd(CitizenStepMotion.Failure.INVALID_TICK::equals));
            assertTrue(motion.sample(CitizenStepMotion.TICKS + 1).isErrAnd(CitizenStepMotion.Failure.INVALID_TICK::equals));
        }
    }

    @Test
    void rejectsAnElevatedPathEvenWhenTheTerrainReaderAdmitsIt() {
        var low = new BlockPoint(0, 64, 0);
        var high = new BlockPoint(1, 65, 0);
        var territory = new Cuboid(new BlockPoint(-1, 62, -1), new BlockPoint(2, 67, 1));
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        for (var start : List.of(low, high)) {
            var goal = start.equals(low) ? high : low;
            var route = CitizenPathSearch.find(territory, start, goal, budget, (from, to) ->
                    from.equals(start) && to.equals(goal)
                            ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                    .ok().toOptional().orElseThrow();
            assertEquals(new CitizenPathSearch.Route(goal, 1), route);
            assertTrue(CitizenStepMotion.between(start, route.next())
                    .isErrAnd(CitizenStepMotion.Failure.INVALID_STEP::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void terrainSamplesFollowTheSweptBodyPhasesAndLandAtExactRestHeight() {
        var lower = new CitizenPosition.Rest(new BlockPoint(0, 64, 0), 0);
        var higher = new CitizenPosition.Rest(new BlockPoint(1, 64, 0), 512);
        var climb = CitizenStepMotion.onTerrain(lower, higher).ok().toOptional().orElseThrow();
        var descent = CitizenStepMotion.onTerrain(higher, lower).ok().toOptional().orElseThrow();
        assertTrue(climb.terrain());
        assertFalse(CitizenStepMotion.between(lower.point(), higher.point()).ok().toOptional().orElseThrow().terrain());
        assertEquals(lower, climb.startRest());
        assertEquals(higher, climb.endRest());
        for (int tick = 0; tick <= CitizenStepMotion.TERRAIN_TICKS; tick++) {
            var out = climb.sample(tick).ok().toOptional().orElseThrow();
            var back = descent.sample(CitizenStepMotion.TERRAIN_TICKS - tick).ok().toOptional().orElseThrow();
            assertEquals(out.x(), back.x());
            assertEquals(out.y(), back.y());
            assertEquals(out.z(), back.z());
            if (tick <= CitizenStepMotion.TERRAIN_TICKS / 2) assertEquals(.5, out.x());
            if (tick >= CitizenStepMotion.TERRAIN_TICKS / 2) assertEquals(64.5, out.y());
        }
        assertEquals(new CitizenStepMotion.Sample(1.5, 64.5, .5, true),
                climb.sample(CitizenStepMotion.TERRAIN_TICKS).ok().toOptional().orElseThrow());
        assertTrue(climb.sample(CitizenStepMotion.TERRAIN_TICKS + 1).isErr());
        assertTrue(CitizenStepMotion.onTerrain(lower, lower).isErr());
        assertTrue(CitizenStepMotion.onTerrain(lower, new CitizenPosition.Rest(higher.point(), 513)).isErr());
        var level = CitizenStepMotion.onTerrain(new CitizenPosition.Rest(lower.point(), 512), higher)
                .ok().toOptional().orElseThrow();
        assertEquals(new CitizenStepMotion.Sample(1, 64.5, .5, false),
                level.sample(CitizenStepMotion.TERRAIN_TICKS / 2).ok().toOptional().orElseThrow());
    }

    @Test
    void scaffoldRungIsReversibleAndNeverTurnsIntoAnOrdinaryStep() {
        var low = new CitizenPosition.Rest(new BlockPoint(3, 70, -5), 0);
        var high = new CitizenPosition.Rest(new BlockPoint(3, 71, -5), 0);
        var up = CitizenStepMotion.onScaffold(low, high).ok().toOptional().orElseThrow();
        var down = CitizenStepMotion.onScaffold(high, low).ok().toOptional().orElseThrow();
        assertTrue(up.scaffold());
        assertFalse(up.terrain());
        assertTrue(CitizenStepMotion.between(low.point(), high.point()).isErr());
        assertTrue(CitizenStepMotion.onTerrain(low, high).isErr());
        int duration = CitizenStepMotion.TERRAIN_TICKS;
        assertEquals(new CitizenStepMotion.Sample(3.5, 70.5, -4.5, false),
                up.sample(duration / 2).ok().toOptional().orElseThrow());
        for (int tick = 0; tick <= duration; tick++) {
            var a = up.sample(tick).ok().toOptional().orElseThrow();
            var b = down.sample(duration - tick).ok().toOptional().orElseThrow();
            assertEquals(a.y(), b.y());
            assertEquals(a.x(), b.x());
            assertEquals(a.z(), b.z());
        }
        assertTrue(up.sample(duration).ok().toOptional().orElseThrow().arrived());
        assertFalse(CitizenStepMotion.between(low.point(), new BlockPoint(4, 70, -5))
                .ok().toOptional().orElseThrow().scaffold());
        assertFalse(CitizenStepMotion.onTerrain(low, new CitizenPosition.Rest(new BlockPoint(4, 70, -5), 512))
                .ok().toOptional().orElseThrow().scaffold());
        assertTrue(CitizenStepMotion.onScaffold(new CitizenPosition.Rest(low.point(), 1), high).isErr());
        assertTrue(CitizenStepMotion.onScaffold(low,
                new CitizenPosition.Rest(new BlockPoint(3, 71, -4), 0)).isErr());
        assertTrue(up.sample(-1).isErrAnd(CitizenStepMotion.Failure.INVALID_TICK::equals));
        assertTrue(up.sample(duration + 1).isErrAnd(CitizenStepMotion.Failure.INVALID_TICK::equals));
        assertTrue(CitizenStepMotion.onScaffold(low, new CitizenPosition.Rest(high.point(), 1)).isErr());
        assertTrue(CitizenStepMotion.onScaffold(low,
                new CitizenPosition.Rest(new BlockPoint(3, 72, -5), 0)).isErr());
        assertTrue(CitizenStepMotion.onScaffold(low,
                new CitizenPosition.Rest(new BlockPoint(4, 71, -5), 0)).isErr());
    }

    @Test
    void rejectsUnsupportedStepsAndDoesNotWrapIntegerCoordinates() {
        var start = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MIN_VALUE);
        var end = new BlockPoint(Integer.MAX_VALUE - 1, 64, Integer.MIN_VALUE);
        var motion = CitizenStepMotion.between(start, end).ok().toOptional().orElseThrow();
        assertEquals(Integer.MAX_VALUE + 0.5, motion.sample(0).ok().toOptional().orElseThrow().x());
        assertEquals(Integer.MAX_VALUE - 0.5, motion.sample(CitizenStepMotion.TICKS).ok().toOptional().orElseThrow().x());
        for (var invalid : List.of(start, new BlockPoint(start.x(), 65, start.z()),
                new BlockPoint(start.x() - 1, 64, start.z() + 1),
                new BlockPoint(Integer.MIN_VALUE, 64, start.z()))) {
            assertTrue(CitizenStepMotion.between(start, invalid).isErrAnd(CitizenStepMotion.Failure.INVALID_STEP::equals));
        }
        assertThrows(NullPointerException.class, () -> CitizenStepMotion.between(null, end));
        assertThrows(NullPointerException.class, () -> CitizenStepMotion.between(start, null));
    }
}
