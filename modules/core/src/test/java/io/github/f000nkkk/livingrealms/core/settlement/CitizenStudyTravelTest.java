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
    void bothOutsideCanFindDeterministicDistinctMeetingPlaces() {
        var area = new Cuboid(new BlockPoint(0, 64, 0), new BlockPoint(3, 64, 3));
        var mentor = new BlockPoint(-1, 64, 0);
        var pupil = new BlockPoint(-1, 64, 2);
        var anchors = CitizenStudyTravel.rendezvousAnchors(area, mentor, pupil);
        assertFalse(anchors.isEmpty());
        assertEquals(new BlockPoint(0, 64, 0), anchors.getFirst());
        assertEquals(anchors, CitizenStudyTravel.rendezvousAnchors(area, mentor, pupil));
        for (var anchor : anchors) {
            assertTrue(area.contains(anchor));
            assertTrue(Math.abs(anchor.x() - mentor.x()) <= CitizenPathSearch.HORIZONTAL_RADIUS);
            var neighbours = CitizenStudyTravel.goals(area, pupil, anchor);
            assertFalse(neighbours.isEmpty());
            assertFalse(neighbours.contains(anchor));
        }
        assertThrows(UnsupportedOperationException.class, anchors::clear);
        assertTrue(CitizenStudyTravel.rendezvousAnchors(area, mentor, mentor).isEmpty());
        assertTrue(CitizenStudyTravel.rendezvousAnchors(area, area.min(), pupil).isEmpty());
        assertTrue(CitizenStudyTravel.rendezvousAnchors(area, mentor, new BlockPoint(-20, 64, 2)).isEmpty());
        assertTrue(CitizenStudyTravel.rendezvousAnchors(new Cuboid(area.min(), area.min()), mentor, pupil).isEmpty());
    }

    @Test
    void rendezvousShortlistIsBoundedAndDoesNotOverflow() {
        var large = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(20, 68, 20));
        var mentor = new BlockPoint(-1, 64, 2);
        var pupil = new BlockPoint(-1, 64, 3);
        assertEquals(CitizenStudyTravel.MAX_RENDEZVOUS_ANCHORS,
                CitizenStudyTravel.rendezvousAnchors(large, mentor, pupil).size());
        int max = Integer.MAX_VALUE;
        var edge = new Cuboid(new BlockPoint(max - 1, 64, max - 1), new BlockPoint(max, 65, max));
        var anchors = CitizenStudyTravel.rendezvousAnchors(edge,
                new BlockPoint(max - 2, 64, max), new BlockPoint(max - 2, 64, max - 1));
        assertFalse(anchors.isEmpty());
        assertTrue(anchors.stream().allMatch(edge::contains));
        assertTrue(CitizenStudyTravel.rendezvousAnchors(edge,
                new BlockPoint(Integer.MIN_VALUE, 64, max),
                new BlockPoint(Integer.MIN_VALUE + 1, 64, max)).isEmpty());
    }

    @Test
    void reservedSchoolSeatsRespectBodyClearanceAndCoordinateLimits() {
        var seat = new BlockPoint(3, 64, 5);
        var cells = CitizenStudyTravel.blockedSeatCells(seat);
        assertEquals(List.of(new BlockPoint(3, 63, 5), seat, new BlockPoint(3, 65, 5)), cells);
        for (var point : cells) {
            assertTrue(CitizenStudyTravel.seatsOverlap(seat, point));
            assertTrue(CitizenStudyTravel.seatsOverlap(point, seat));
        }
        assertFalse(CitizenStudyTravel.seatsOverlap(seat, new BlockPoint(3, 66, 5)));
        assertFalse(CitizenStudyTravel.seatsOverlap(seat, new BlockPoint(4, 64, 5)));
        var min = new BlockPoint(3, Integer.MIN_VALUE, 5);
        var max = new BlockPoint(3, Integer.MAX_VALUE, 5);
        assertFalse(CitizenStudyTravel.seatsOverlap(min, max));
        assertEquals(List.of(min, new BlockPoint(3, Integer.MIN_VALUE + 1, 5)),
                CitizenStudyTravel.blockedSeatCells(min));
        assertEquals(List.of(new BlockPoint(3, Integer.MAX_VALUE - 1, 5), max),
                CitizenStudyTravel.blockedSeatCells(max));
        assertThrows(UnsupportedOperationException.class, cells::clear);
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
