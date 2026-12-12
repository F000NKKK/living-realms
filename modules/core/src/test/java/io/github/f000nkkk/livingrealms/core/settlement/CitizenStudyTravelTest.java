package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenStudyTravelTest {
    @Test
    void adjacentDestinationsRespectAreaAndLocalWindow() {
        var area = new Cuboid(new BlockPoint(0, 64, 0), new BlockPoint(4, 66, 4));
        var teacher = new BlockPoint(0, 64, 2);
        var pupil = new BlockPoint(-1, 64, 2);
        assertEquals(List.of(new BlockPoint(0, 64, 1), new BlockPoint(0, 64, 3), new BlockPoint(1, 64, 2)),
                CitizenStudyTravel.goals(area, pupil, teacher));
        assertEquals(List.of(new BlockPoint(0, 64, 1), new BlockPoint(0, 64, 3)),
                CitizenStudyTravel.goals(area, new BlockPoint(-4, 64, 2), teacher));
        assertTrue(CitizenStudyTravel.goals(area, teacher, teacher).isEmpty());
        assertTrue(CitizenStudyTravel.goals(area, pupil, pupil).isEmpty());
        assertTrue(CitizenStudyTravel.goals(area, new BlockPoint(-1, 61, 2), teacher).isEmpty());
        assertTrue(CitizenStudyTravel.goals(area, new BlockPoint(-10, 64, 2), teacher).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> CitizenStudyTravel.goals(area, pupil, teacher).clear());
    }

    @Test
    void schoolGoalsAreIndependentOfWhichParticipantTravels() {
        var area = new Cuboid(new BlockPoint(0, 64, 0), new BlockPoint(4, 66, 4));
        var inside = new BlockPoint(0, 64, 2);
        var outside = new BlockPoint(-1, 64, 2);
        // The first point is always the mover, regardless of lesson role.
        var expected = List.of(new BlockPoint(0, 64, 1),
                new BlockPoint(0, 64, 3), new BlockPoint(1, 64, 2));
        assertEquals(expected, CitizenStudyTravel.goals(area, outside, inside));
        assertTrue(CitizenStudyTravel.goals(area, inside, outside).isEmpty());
        assertTrue(CitizenStudyTravel.goals(area, outside, new BlockPoint(-2, 64, 2)).isEmpty());
        assertTrue(CitizenStudyTravel.goals(area, inside, new BlockPoint(1, 64, 2)).isEmpty());
        assertFalse(expected.contains(inside));
    }

    @Test
    void extremeCoordinatesNeverWrapToOppositeSide() {
        int min = Integer.MIN_VALUE, max = Integer.MAX_VALUE;
        var west = new Cuboid(new BlockPoint(min, 64, min), new BlockPoint(min + 3, 66, min + 3));
        var east = new Cuboid(new BlockPoint(max - 3, 64, max - 3), new BlockPoint(max, 66, max));
        assertEquals(List.of(new BlockPoint(min, 64, min + 1), new BlockPoint(min + 1, 64, min)),
                CitizenStudyTravel.goals(west, new BlockPoint(min, 63, min), new BlockPoint(min, 64, min)));
        assertEquals(List.of(new BlockPoint(max - 1, 64, max), new BlockPoint(max, 64, max - 1)),
                CitizenStudyTravel.goals(east, new BlockPoint(max, 63, max), new BlockPoint(max, 64, max)));
        assertThrows(NullPointerException.class, () -> CitizenStudyTravel.goals(null, west.min(), east.max()));
        assertThrows(NullPointerException.class, () -> CitizenStudyTravel.goals(west, null, west.min()));
        assertThrows(NullPointerException.class, () -> CitizenStudyTravel.goals(west, east.max(), null));
    }
}
