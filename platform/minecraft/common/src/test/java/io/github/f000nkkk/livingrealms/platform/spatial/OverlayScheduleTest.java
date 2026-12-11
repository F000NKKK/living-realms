package io.github.f000nkkk.livingrealms.platform.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverlayScheduleTest {

    @Test
    void preservesTenTickCadenceOnSmallServers() {
        for (int count = 1; count <= OverlaySchedule.PLAYERS_PER_PERIOD; count++) {
            var schedule = new OverlaySchedule();
            for (int tick = 0; tick < 40; tick++) {
                int phase = tick % OverlaySchedule.PERIOD_TICKS;
                assertEquals(phase < count ? phase : OverlaySchedule.NO_PLAYER, schedule.next(count));
            }
        }
    }

    @Test
    void boundsWorkAndVisitsEveryPlayerInRoundRobinOrder() {
        var schedule = new OverlaySchedule();
        int count = 17;
        int visits = 0;
        for (int tick = 0; tick < 170; tick++) {
            int index = schedule.next(count);
            if (tick % OverlaySchedule.PERIOD_TICKS < OverlaySchedule.PLAYERS_PER_PERIOD) {
                assertEquals(visits % count, index);
                visits++;
            } else {
                assertEquals(OverlaySchedule.NO_PLAYER, index);
            }
        }
        assertEquals(68, visits);
    }

    @Test
    void emptyListResetsCursorAndInvalidCountDoesNotAdvancePhase() {
        var schedule = new OverlaySchedule();
        assertThrows(IllegalArgumentException.class, () -> schedule.next(-1));
        assertEquals(0, schedule.next(17));
        assertEquals(1, schedule.next(17));
        assertEquals(2, schedule.next(17));
        assertEquals(OverlaySchedule.NO_PLAYER, schedule.next(0));
        for (int tick = 4; tick < OverlaySchedule.PERIOD_TICKS; tick++) {
            assertEquals(OverlaySchedule.NO_PLAYER, schedule.next(0));
        }
        assertEquals(0, schedule.next(17));
        assertEquals(1, schedule.next(17));
        for (int tick = 0; tick < 100; tick++) {
            int count = tick % 7;
            int index = schedule.next(count);
            assertTrue(index == OverlaySchedule.NO_PLAYER || (index >= 0 && index < count));
        }
    }

    @Test
    void normalizesCursorAfterShrinkAndWrapsBeforePopulationGrowth() {
        var schedule = new OverlaySchedule();
        for (int tick = 0; tick < OverlaySchedule.PERIOD_TICKS; tick++) {
            schedule.next(17);
        }
        assertEquals(0, schedule.next(2));
        assertEquals(1, schedule.next(2));
        for (int tick = 2; tick < OverlaySchedule.PERIOD_TICKS; tick++) {
            assertEquals(OverlaySchedule.NO_PLAYER, schedule.next(2));
        }
        assertEquals(0, schedule.next(17));
    }
}
