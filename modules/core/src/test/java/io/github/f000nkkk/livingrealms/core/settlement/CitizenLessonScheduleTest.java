package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;
import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenLessonScheduleTest {
    private static final UUID HOME = new UUID(0, 100), OTHER = new UUID(0, 200);
    private static UUID id(int n) { return new UUID(0, n); }
    private static CitizenLessonSchedule.Lesson<String> lesson(UUID settlement, int mentor, int learner,
            long end, String label) {
        return new CitizenLessonSchedule.Lesson<>(settlement, id(mentor), id(learner), end, label);
    }

    @Test
    void independentSettlementsAndParticipantExclusivityWithBoundedCapacity() {
        var budget = new MemoryBudget(3 * CitizenLessonSchedule.RETAINED_BYTES);
        var schedule = new CitizenLessonSchedule<String>(budget, 3, 2);
        assertTrue(schedule.admit(lesson(HOME, 1, 2, 10, "first")));
        assertFalse(schedule.admit(lesson(OTHER, 2, 3, 10, "learner becomes teacher")));
        assertFalse(schedule.admit(lesson(OTHER, 3, 1, 10, "teacher becomes learner")));
        assertTrue(schedule.admit(lesson(HOME, 3, 4, 20, "second")));
        assertFalse(schedule.hasRoom(HOME));
        assertFalse(schedule.admit(lesson(HOME, 5, 6, 10, "local full")));
        assertTrue(schedule.admit(lesson(OTHER, 5, 6, 10, "third")));
        assertEquals(0, schedule.remaining());
        assertFalse(schedule.hasRoom(OTHER));
        assertFalse(schedule.admit(lesson(OTHER, 7, 8, 10, "world full")));
        assertTrue(schedule.busy(id(1)));
        assertTrue(schedule.busy(id(6)));
        assertFalse(schedule.busy(id(8)));
        assertEquals(3 * CitizenLessonSchedule.RETAINED_BYTES, budget.reservedBytes());

        var checked = new ArrayList<String>();
        assertTrue(schedule.poll(9, label -> { checked.add(label); return true; }).isEmpty());
        assertEquals(List.of("first", "second", "third"), checked);
        // Even when due, an invalid lesson cannot grant experience.
        assertEquals(List.of("first"), schedule.poll(10, label -> !label.equals("third")));
        assertEquals(2, schedule.remaining());
        assertEquals(CitizenLessonSchedule.RETAINED_BYTES, budget.reservedBytes());
        assertFalse(schedule.busy(id(1)));
        assertFalse(schedule.busy(id(6)));
        assertTrue(schedule.busy(id(3)));
        assertTrue(schedule.admit(lesson(OTHER, 1, 2, 30, "new")));
        assertTrue(schedule.poll(10, label -> true).isEmpty());
        assertEquals(List.of("second"), schedule.poll(20, label -> true));
        assertFalse(schedule.busy(id(4)));
        schedule.clear();
        schedule.clear();
        assertEquals(3, schedule.remaining());
        assertTrue(schedule.hasRoom(HOME));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void memoryPressureAdaptsAdmissionsAndCancellationReleasesCapacity() {
        var budget = new MemoryBudget(CitizenLessonSchedule.RETAINED_BYTES);
        var schedule = new CitizenLessonSchedule<String>(budget, 4, 2);
        assertTrue(schedule.admit(lesson(HOME, 1, 2, 20, "a")));
        assertEquals(3, schedule.remaining());
        assertFalse(schedule.hasRoom(OTHER));
        assertFalse(schedule.admit(lesson(OTHER, 3, 4, 20, "b")));
        assertFalse(schedule.busy(id(3)));
        assertTrue(schedule.poll(1, ignored -> false).isEmpty());
        assertEquals(0, budget.reservedBytes());
        assertTrue(schedule.admit(lesson(OTHER, 3, 4, 20, "b")));
        var completed = schedule.poll(20, ignored -> true);
        assertEquals(List.of("b"), completed);
        assertThrows(UnsupportedOperationException.class, completed::clear);
        assertTrue(schedule.poll(21, ignored -> true).isEmpty());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void independentVisitsCanCancelExactPayloadAndTransferMemoryToLesson() {
        long bytes = CitizenLessonSchedule.RETAINED_BYTES;
        var budget = new MemoryBudget(3 * bytes);
        var visits = new CitizenLessonSchedule<String>(budget, 3, 2);
        var lessons = new CitizenLessonSchedule<String>(budget, 4, 2);
        var first = new String("first");
        var second = new String("second");
        var third = new String("third");
        assertTrue(visits.admit(lesson(HOME, 1, 2, 0, first)));
        assertTrue(visits.admit(lesson(HOME, 3, 4, 0, second)));
        assertFalse(visits.hasCapacity(HOME));
        assertFalse(visits.admit(lesson(OTHER, 2, 5, 0, "conflict")));
        assertTrue(visits.admit(lesson(OTHER, 5, 6, 0, third)));
        assertEquals(0, budget.availableBytes());
        assertTrue(lessons.hasCapacity(HOME));
        assertFalse(lessons.hasRoom(HOME));
        var snapshot = visits.snapshot();
        assertEquals(List.of(first, second, third), snapshot);
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        assertFalse(visits.cancel(id(2), new String("first")));
        assertTrue(visits.cancel(id(2), first));
        assertFalse(visits.cancel(id(2), first));
        assertTrue(lessons.admit(lesson(HOME, 1, 2, 100, first)));
        assertFalse(visits.busy(id(1)));
        assertTrue(lessons.busy(id(1)));
        assertEquals(List.of(second, third), visits.snapshot());
        assertEquals(List.of(first, second, third), snapshot);
        assertTrue(visits.busy(id(3)));
        assertTrue(visits.busy(id(6)));
        assertEquals(3 * bytes, budget.reservedBytes());
        visits.clear();
        assertEquals(bytes, budget.reservedBytes());
        lessons.clear();
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void classroomSharesOnlyItsMentorAndReleasesEachPupilIndependently() {
        long bytes = CitizenLessonSchedule.RETAINED_BYTES;
        var budget = new MemoryBudget(5 * bytes);
        var schedule = new CitizenLessonSchedule<String>(budget, 5, 4);
        var anchor = new String("first");
        assertTrue(schedule.admit(lesson(HOME, 1, 2, 100, anchor)));
        assertFalse(schedule.admit(lesson(HOME, 1, 3, 100, "ordinary")));
        assertFalse(schedule.admitGroupMember(lesson(HOME, 1, 3, 100, "wrong anchor"),
                id(2), new String("first"), 3));
        assertFalse(schedule.admitGroupMember(lesson(OTHER, 1, 3, 100, "other home"), id(2), anchor, 3));
        assertFalse(schedule.admitGroupMember(lesson(HOME, 1, 3, 101, "late"), id(2), anchor, 3));
        assertFalse(schedule.admitGroupMember(lesson(HOME, 5, 3, 100, "wrong teacher"), id(2), anchor, 3));
        assertTrue(schedule.admitGroupMember(lesson(HOME, 1, 3, 100, "second"), id(2), anchor, 3));
        assertTrue(schedule.admitGroupMember(lesson(HOME, 1, 4, 100, "third"), id(2), anchor, 3));
        assertFalse(schedule.admitGroupMember(lesson(HOME, 1, 5, 100, "fourth"), id(2), anchor, 3));
        assertFalse(schedule.admit(lesson(OTHER, 3, 5, 100, "busy pupil")));
        assertFalse(schedule.admit(lesson(OTHER, 5, 1, 100, "busy mentor")));
        assertEquals(3 * bytes, budget.reservedBytes());

        assertTrue(schedule.cancel(id(2), anchor));
        assertTrue(schedule.busy(id(1)));
        assertFalse(schedule.busy(id(2)));
        assertTrue(schedule.poll(99, label -> !label.equals("second")).isEmpty());
        assertTrue(schedule.busy(id(1)));
        assertFalse(schedule.busy(id(3)));
        assertEquals(bytes, budget.reservedBytes());
        assertEquals(List.of("third"), schedule.poll(100, ignored -> true));
        assertFalse(schedule.busy(id(1)));
        assertFalse(schedule.busy(id(4)));
        assertTrue(schedule.poll(101, ignored -> true).isEmpty());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void classroomStillHonoursWorldLocalAndMemoryLimits() {
        long bytes = CitizenLessonSchedule.RETAINED_BYTES;
        var budget = new MemoryBudget(2 * bytes);
        var schedule = new CitizenLessonSchedule<String>(budget, 4, 2);
        var anchor = "first";
        assertTrue(schedule.admit(lesson(HOME, 1, 2, 100, anchor)));
        assertTrue(schedule.admitGroupMember(lesson(HOME, 1, 3, 100, "second"), id(2), anchor, 3));
        assertFalse(schedule.admitGroupMember(lesson(HOME, 1, 4, 100, "third"), id(2), anchor, 3));
        assertFalse(schedule.admit(lesson(OTHER, 5, 6, 100, "other")));
        schedule.clear();
        assertFalse(schedule.busy(id(1)));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsInvalidContract() {
        var budget = new MemoryBudget(1024);
        assertThrows(IllegalArgumentException.class, () -> new CitizenLessonSchedule<String>(budget, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenLessonSchedule<String>(budget, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new CitizenLessonSchedule<String>(budget, 1, 2));
        assertThrows(NullPointerException.class, () -> new CitizenLessonSchedule<String>(null, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> lesson(HOME, 1, 1, 1, "self"));
        assertThrows(IllegalArgumentException.class, () -> lesson(HOME, 1, 2, -1, "past"));
        var schedule = new CitizenLessonSchedule<String>(budget, 1, 1);
        assertThrows(NullPointerException.class, () -> schedule.admit(null));
        assertThrows(NullPointerException.class, () -> schedule.busy(null));
        assertThrows(NullPointerException.class, () -> schedule.hasRoom(null));
        assertThrows(NullPointerException.class, () -> schedule.poll(0, null));
        assertThrows(IllegalArgumentException.class, () -> schedule.poll(-1, ignored -> true));
    }
}
