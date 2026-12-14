package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenWalkWitnessTest {
    private static final BlockPoint START = new BlockPoint(0, 64, 0);
    private static final BlockPoint FIRST = new BlockPoint(1, 64, 0);
    private static final BlockPoint GOAL = new BlockPoint(2, 64, 0);

    @Test
    void checksTheGoalCommittedPositionAndBudgetBeforeReusingTheSuffix() {
        var route = CitizenRouteTask.start(START, GOAL);
        var cells = new ArrayList<>(List.of(START, FIRST, GOAL));
        var witness = new CitizenWalkWitness(cells, 0);
        cells.clear();
        assertTrue(witness.applies(route));
        assertEquals(START, witness.current());
        assertEquals(FIRST, witness.next());
        assertEquals(2, witness.remaining());
        assertFalse(witness.applies(CitizenRouteTask.start(FIRST, GOAL)));
        assertFalse(witness.applies(CitizenRouteTask.start(START, FIRST)));
        assertFalse(witness.applies(new CitizenRouteTask(START, GOAL, 1)));
        assertTrue(witness.afterCommitted(FIRST, FIRST).isNone());
        assertTrue(witness.afterCommitted(START, GOAL).isNone());

        var committed = route.advance(START, FIRST).ok().toOptional().orElseThrow();
        var suffix = witness.afterCommitted(START, FIRST).toOptional().orElseThrow();
        assertEquals(witness.cells(), suffix.cells());
        assertTrue(suffix.applies(committed));
        assertFalse(suffix.applies(route));
        assertEquals(GOAL, suffix.next());
        assertEquals(1, suffix.remaining());
        assertTrue(suffix.afterCommitted(FIRST, GOAL).isNone());
    }

    @Test
    void onlyAFlatLowerBoundCanSkipTheBuildersScaffoldSearch() {
        var direct = new CitizenWalkWitness(List.of(START, FIRST, GOAL), 0);
        assertTrue(direct.atFlatLowerBound());
        var detour = new CitizenWalkWitness(List.of(START, new BlockPoint(0, 64, 1),
                new BlockPoint(1, 64, 1), FIRST, GOAL), 0);
        assertFalse(detour.atFlatLowerBound());
        var remaining = new CitizenWalkWitness(detour.cells(), 3);
        assertTrue(remaining.atFlatLowerBound());
        var changingHeight = new CitizenWalkWitness(List.of(START, new BlockPoint(1, 65, 0)), 0);
        assertFalse(changingHeight.atFlatLowerBound());
    }

    @Test
    void rejectsShortOverlongAndExhaustedPaths() {
        assertThrows(IllegalArgumentException.class, () -> new CitizenWalkWitness(List.of(START), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new CitizenWalkWitness(Collections.nCopies(CitizenRouteTask.MAX_STEPS + 2, START), 0));
        assertThrows(IllegalArgumentException.class, () -> new CitizenWalkWitness(List.of(START, FIRST), -1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenWalkWitness(List.of(START, FIRST), 1));
        assertEquals(CitizenRouteTask.MAX_STEPS,
                new CitizenWalkWitness(Collections.nCopies(CitizenRouteTask.MAX_STEPS + 1, START), 0).remaining());
    }
}
