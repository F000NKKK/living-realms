package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.HashSet;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenHomeRestTest {
    @Test
    void eveningWindowRepeatsAndLeavesMorningAvailable() {
        assertFalse(CitizenHomeRest.night(-1));
        assertFalse(CitizenHomeRest.night(12999));
        assertTrue(CitizenHomeRest.night(13000));
        assertTrue(CitizenHomeRest.night(22999));
        assertFalse(CitizenHomeRest.night(23000));
        assertTrue(CitizenHomeRest.night(37000));
        assertFalse(CitizenHomeRest.night(47000));
    }

    @Test
    void homeGoalsStayInsideLocalLevelWalkingWindow() {
        var inside = new Cuboid(new BlockPoint(3, 64, 0), new BlockPoint(5, 64, 2));
        var goals = CitizenHomeRest.goals(inside, new BlockPoint(0, 64, 0));
        assertEquals(6, goals.size());
        assertEquals(goals.size(), new HashSet<>(goals).size());
        assertEquals(new BlockPoint(3, 64, 0), goals.getFirst());
        assertTrue(goals.stream().allMatch(inside::contains));
        assertTrue(CitizenHomeRest.goals(inside, new BlockPoint(0, 63, 0)).isEmpty());
        assertTrue(CitizenHomeRest.goals(inside, new BlockPoint(-2, 64, 0)).isEmpty());
        assertTrue(CitizenHomeRest.goals(new Cuboid(new BlockPoint(0, 64, 0),
                new BlockPoint(3, 64, 3)), new BlockPoint(0, 64, 0)).isEmpty());
        assertTrue(CitizenHomeRest.goals(new Cuboid(new BlockPoint(0, 64, 0),
                new BlockPoint(1, 65, 1)), new BlockPoint(0, 64, 0)).isEmpty());
        assertThrows(UnsupportedOperationException.class, goals::clear);
        var edge = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 2, 64, 0),
                new BlockPoint(Integer.MAX_VALUE, 64, 2));
        assertEquals(9, CitizenHomeRest.goals(edge, new BlockPoint(Integer.MAX_VALUE, 64, 0)).size());
        assertTrue(CitizenHomeRest.goals(edge, new BlockPoint(Integer.MIN_VALUE, 64, 0)).isEmpty());
    }

    @Test
    void bedsAreCapacityNotExtraStandingSpaces() {
        assertTrue(CitizenHomeRest.hasRoom(2, 0));
        assertTrue(CitizenHomeRest.hasRoom(2, 1));
        assertFalse(CitizenHomeRest.hasRoom(2, 2));
        assertFalse(CitizenHomeRest.hasRoom(0, 0));
        assertFalse(CitizenHomeRest.hasRoom(2, 3));
        assertThrows(IllegalArgumentException.class, () -> CitizenHomeRest.hasRoom(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenHomeRest.hasRoom(1, -1));
    }
}
