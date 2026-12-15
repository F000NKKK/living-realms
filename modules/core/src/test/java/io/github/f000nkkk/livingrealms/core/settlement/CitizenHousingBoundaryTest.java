package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenHousingBoundaryTest {
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final UUID A = new UUID(0, 3);
    private static final UUID B = new UUID(0, 4);
    private static final UUID C = new UUID(0, 5);
    private static final UUID D = new UUID(0, 6);
    private static final UUID E = new UUID(0, 7);
    private static final UUID F = new UUID(0, 8);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId NETHER = new NamespacedId("minecraft", "the_nether");

    private static BlockPoint p(int x, int y, int z) {
        return new BlockPoint(x, y, z);
    }

    private static CitizenPosition.State child(UUID id, UUID home, UUID mother, UUID father) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, home), none(),
                none(), none(), some((CitizenLineage) new CitizenLineage.Parents(mother, father)));
    }

    @Test
    void homeGoalsRejectOutOfWindowCellsOnEitherAxisAndFamilyUsesBothParentLinks() {
        int radius = CitizenPathSearch.HORIZONTAL_RADIUS;
        var start = p(0, 64, 0);
        assertEquals(List.of(p(radius, 64, radius)), CitizenHomeRest.goals(
                new Cuboid(p(radius, 64, radius), p(radius + 1, 64, radius + 1)), start));
        assertEquals(List.of(), CitizenHomeRest.goals(
                new Cuboid(p(0, 64, radius + 1), p(0, 64, radius + 1)), start));
        var self = child(A, HOME, B, C);
        for (var pair : List.of(List.of(B, D), List.of(D, B), List.of(C, D), List.of(D, C))) {
            var sibling = child(E, HOME, pair.getFirst(), pair.getLast());
            assertEquals(Set.of(B, C, E), CitizenHomeRest.family(HOME, A,
                    List.of(self, sibling, child(F, OTHER, B, C))));
        }
        assertEquals(Set.of(B, C), CitizenHomeRest.family(HOME, A, List.of(self, child(E, HOME, D, F))));
        assertEquals(Set.of(B, C, E, D), CitizenHomeRest.family(HOME, A, List.of(self, child(E, HOME, D, A))));
        assertEquals(Set.of(B, C, E, D), CitizenHomeRest.family(HOME, A, List.of(self, child(E, HOME, A, D))));
    }

    @Test
    void bedGeometryOverlapAndReservationsCoverAllEndpointOrientations() {
        var head = p(0, 64, 0);
        var foot = p(1, 64, 0);
        var bed = new CitizenBedReservations.Bed(WORLD, head, foot);
        assertFalse(bed.adjacent(head));
        assertFalse(bed.adjacent(foot));
        assertTrue(bed.adjacent(p(-1, 64, 0)));
        assertTrue(bed.adjacent(p(2, 64, 0)));
        assertFalse(bed.adjacent(p(0, 65, 1)));
        assertFalse(bed.adjacent(p(5, 64, 0)));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBedReservations.Bed(WORLD, head, p(1, 65, 0)));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBedReservations.Bed(WORLD, head, p(2, 64, 0)));
        assertTrue(bed.overlaps(new CitizenBedReservations.Bed(WORLD, head, p(0, 64, 1))));
        assertTrue(bed.overlaps(new CitizenBedReservations.Bed(WORLD, p(0, 64, 1), head)));
        assertTrue(bed.overlaps(new CitizenBedReservations.Bed(WORLD, foot, p(1, 64, 1))));
        assertTrue(bed.overlaps(new CitizenBedReservations.Bed(WORLD, p(1, 64, 1), foot)));
        assertFalse(bed.overlaps(new CitizenBedReservations.Bed(NETHER, head, foot)));
        assertFalse(bed.overlaps(new CitizenBedReservations.Bed(WORLD, p(5, 64, 0), p(6, 64, 0))));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBedReservations(0));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBedReservations(65));
        var leases = new CitizenBedReservations(2);
        var stance = p(0, 64, 1);
        assertFalse(leases.reserve(A, null, stance));
        assertFalse(leases.reserve(A, bed, null));
        assertFalse(leases.reserve(A, bed, head));
        assertTrue(leases.reserve(A, bed, stance));
        assertFalse(leases.reserve(A, bed, p(1, 64, 1)));
        var next = new CitizenBedReservations.Bed(WORLD, p(0, 64, 2), p(1, 64, 2));
        assertFalse(leases.reserve(B, next, stance));
        assertTrue(leases.reserve(B, next, p(0, 64, 3)));
        assertFalse(leases.available(C, new CitizenBedReservations.Bed(NETHER, head, foot)));
        leases.clear();
        assertTrue(leases.next().isEmpty());
    }

    @Test
    void everyInvalidHousingAndFoodFieldRejectsIndependently() {
        long[][] invalid = {{-1,0,0,0,0,0},{1,-1,0,0,0,0},{1,2,0,0,0,0},
                {1,0,-1,0,0,0},{1,0,0,-1,0,0},{1,0,0,0,-1,0},{1,0,0,0,0,-1}};
        for (var v : invalid) assertThrows(IllegalArgumentException.class,
                () -> new SettlementDevelopment.Housing(v[0], v[1], v[2], (int)v[3], v[4], (int)v[5], true, false));
        assertThrows(ArithmeticException.class, () -> new SettlementDevelopment.Housing(
                Long.MAX_VALUE, 0, 0, 0, 0, 0, true, false));
        assertThrows(IllegalArgumentException.class, () -> new SettlementDevelopment.Food(0, false, false, 0));
        assertThrows(IllegalArgumentException.class, () -> new SettlementDevelopment.Food(1, true, false, -1));
        assertThrows(IllegalArgumentException.class, () -> new SettlementDevelopment.Food(1, false, true, 0));
        assertThrows(ArithmeticException.class, () -> new SettlementDevelopment.Food(Long.MAX_VALUE, true, true, 0));
        var food = new SettlementDevelopment.Food(1, true, true, 0);
        assertEquals(SettlementDevelopment.FoodNext.STOCKPILE, food.next());
        assertEquals(SettlementDevelopment.FoodNext.READY,
                new SettlementDevelopment.Food(1, true, true, food.targetUnits()).next());
    }

    @Test
    void studyTravelRejectsDistantAxisAndCoincidentParticipants() {
        var area = new Cuboid(p(0, 64, 0), p(2, 64, 2));
        var teacher = p(1, 64, 1);
        int radius = CitizenPathSearch.HORIZONTAL_RADIUS;
        assertTrue(CitizenStudyTravel.goals(area, p(1, 64, radius + 5), teacher).isEmpty());
        assertTrue(CitizenStudyTravel.rendezvousAnchors(area, p(-1, 64, 0), p(-1, 64, 0)).isEmpty());
        assertTrue(CitizenStudyTravel.rendezvousAnchors(area, p(1, 64, 1), p(-1, 64, 0)).isEmpty());
        assertTrue(CitizenStudyTravel.rendezvousAnchors(area, p(-1, 64, 0), p(1, 64, 1)).isEmpty());
        assertFalse(CitizenStudyTravel.seatsOverlap(p(1, 64, 1), p(1, 64, 2)));
        assertFalse(CitizenStudyTravel.seatsOverlap(p(1, 64, 1), p(1, 66, 1)));
        assertTrue(CitizenStudyTravel.seatsOverlap(p(1, 64, 1), p(1, 65, 1)));
    }

    @Test
    void idleAndGroupLessonRefusalsPreserveLiveReservations() {
        var budget = new MemoryBudget(8192);
        var idle = new CitizenIdleSchedule<String>(budget, 2);
        assertFalse(idle.offer(A, -1, "invalid"));
        assertTrue(idle.offer(A, 5, "rest"));
        assertFalse(idle.offer(A, 5, "duplicate"));
        assertTrue(idle.offer(B, 5, "other"));
        assertFalse(idle.offer(C, 5, "full"));
        idle.clear();
        assertEquals(0, budget.reservedBytes());

        var denied = new CitizenLessonSchedule<Object>(new MemoryBudget(0), 2, 2);
        var refused = new CitizenLessonSchedule.Lesson<>(HOME, A, B, 10, new Object());
        assertTrue(denied.hasCapacity(HOME));
        assertFalse(denied.hasRoom(HOME));
        assertFalse(denied.admit(refused));
        assertFalse(denied.busy(A));
        assertFalse(denied.busy(B));
        assertEquals(2, denied.remaining());

        var lessons = new CitizenLessonSchedule<Object>(budget, 4, 4);
        var payload = new Object();
        var group = new Object();
        var original = new CitizenLessonSchedule.Lesson<>(HOME, A, B, 10, payload);
        var member = new CitizenLessonSchedule.Lesson<>(HOME, A, C, 10, group);
        assertTrue(lessons.admit(original));
        long retained = budget.reservedBytes();
        assertThrows(IllegalArgumentException.class, () -> lessons.admitGroupMember(member, B, payload, 1));
        assertFalse(lessons.admitGroupMember(member, D, payload, 2));
        assertFalse(lessons.admitGroupMember(member, B, new Object(), 2));
        assertFalse(lessons.admitGroupMember(new CitizenLessonSchedule.Lesson<>(HOME, A, B, 10, group), B, payload, 2));
        assertFalse(lessons.admitGroupMember(new CitizenLessonSchedule.Lesson<>(HOME, D, C, 10, group), B, payload, 2));
        assertFalse(lessons.admitGroupMember(new CitizenLessonSchedule.Lesson<>(OTHER, A, C, 10, group), B, payload, 2));
        assertFalse(lessons.admitGroupMember(new CitizenLessonSchedule.Lesson<>(HOME, A, C, 11, group), B, payload, 2));
        assertEquals(retained, budget.reservedBytes());
        assertTrue(lessons.admitGroupMember(member, B, payload, 2));
        assertFalse(lessons.admitGroupMember(new CitizenLessonSchedule.Lesson<>(HOME, A, D, 10, new Object()), B, payload, 2));
        assertTrue(lessons.cancel(B, payload));
        assertTrue(lessons.busy(A));
        assertFalse(lessons.busy(B));
        assertEquals(List.of(group), lessons.poll(10, ignored -> true));
        assertFalse(lessons.busy(A));
        assertFalse(lessons.busy(C));
        assertEquals(0, budget.reservedBytes());
    }
}
