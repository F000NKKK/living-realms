package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CitizenIdleScheduleTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);

    @Test
    void separateResidentsStayQueuedEvenWhenReadinessOrderDiffers() {
        var budget = new MemoryBudget(3 * CitizenIdleSchedule.RETAINED_BYTES);
        var schedule = new CitizenIdleSchedule<String>(budget, 2);
        assertTrue(schedule.offer(FIRST, 28, "first"));
        assertTrue(schedule.offer(SECOND, 24, "second"));
        assertFalse(schedule.offer(FIRST, 23, "replacement"));
        assertFalse(schedule.offer(THIRD, 21, "over capacity"));
        assertEquals(2 * CitizenIdleSchedule.RETAINED_BYTES, budget.reservedBytes());
        assertTrue(schedule.poll(23, true).isNone());
        assertTrue(schedule.poll(24, false).isNone()); // Authoritative work has the apply slot.
        assertEquals("second", schedule.poll(25, true).toOptional().orElseThrow());
        assertTrue(schedule.poll(27, true).isNone());
        assertEquals("first", schedule.poll(28, true).toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void sharedApplySlotConsumesOnlyOneAndExpiryDoesNotConsumeAnother() {
        var budget = new MemoryBudget(2 * CitizenIdleSchedule.RETAINED_BYTES);
        var schedule = new CitizenIdleSchedule<String>(budget, 4);
        assertFalse(schedule.offer(FIRST, -1, "negative"));
        assertTrue(schedule.poll(1, true).isNone());
        assertTrue(schedule.offer(FIRST, 30, "first"));
        assertTrue(schedule.offer(SECOND, 30, "second"));
        assertFalse(schedule.offer(THIRD, 30, "over budget"));
        assertEquals("first", schedule.poll(30, true).toOptional().orElseThrow());
        assertTrue(schedule.offer(THIRD, 49, "third"));
        assertTrue(schedule.poll(49, false).isNone());
        assertEquals("third", schedule.poll(50, true).toOptional().orElseThrow()); // second expired
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void shutdownReleasesLeasesAndDiscardsPendingContext() {
        var budget = new MemoryBudget(CitizenIdleSchedule.RETAINED_BYTES);
        assertThrows(IllegalArgumentException.class, () -> new CitizenIdleSchedule<String>(budget, 0));
        var queue = new CitizenIdleSchedule<String>(budget, 1);
        assertTrue(queue.offer(FIRST, Long.MAX_VALUE - 1, "stale"));
        queue.clear();
        assertTrue(queue.poll(Long.MAX_VALUE, true).isNone());
        assertEquals(0, budget.reservedBytes());
        assertTrue(queue.offer(FIRST, Long.MAX_VALUE - 1, "fresh"));
        assertEquals("fresh", queue.poll(Long.MAX_VALUE, true).toOptional().orElseThrow());
    }
}
