package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropRetirementTest {
    private static final UiBackdropPlan PLAN = new UiBackdropPlan(3, 5);

    @Test
    void timeoutPreservesGenerationAndCompletionReleasesFenceBeforeLrmsTargets() {
        var budget = new MemoryBudget(PLAN.bytes());
        var events = new ArrayList<String>();
        var targets = new UiBackdropTargets<AutoCloseable>(budget,
                (width, height) -> () -> events.add("target"), (target, width, height) -> {});
        assertTrue(targets.prepare(PLAN).isOk());
        Runnable fence = () -> {
            assertEquals(PLAN.bytes(), budget.reservedBytes());
            events.add("fence");
        };
        assertFalse(UiBackdropRetirement.finish(() -> false, fence, targets::close));
        assertTrue(events.isEmpty());
        assertEquals(PLAN.bytes(), budget.reservedBytes());
        assertTrue(UiBackdropRetirement.finish(() -> true, fence, targets::close));
        assertEquals(List.of("fence", "target", "target", "target"), events);
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void pollingOrFenceFailureNeverDestroysTargetsOrReleasesCharge() {
        var budget = new MemoryBudget(PLAN.bytes());
        var events = new ArrayList<String>();
        var targets = new UiBackdropTargets<AutoCloseable>(budget,
                (width, height) -> () -> events.add("target"), (target, width, height) -> {});
        assertTrue(targets.prepare(PLAN).isOk());
        var failure = new IllegalStateException("fixture");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                UiBackdropRetirement.finish(() -> { throw failure; },
                        () -> events.add("fence"), targets::close)));
        assertTrue(events.isEmpty());
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                UiBackdropRetirement.finish(() -> true, () -> { throw failure; }, targets::close)));
        assertTrue(events.isEmpty());
        assertEquals(PLAN.bytes(), budget.reservedBytes());
        // Fixture cleanup after the simulated foreign failure; production quarantines the generation.
        targets.close();
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void targetFailureDoesNotLeaveCompletedFenceOpenAndKeepsLrmsCharge() {
        var budget = new MemoryBudget(PLAN.bytes());
        var events = new ArrayList<String>();
        var targets = new UiBackdropTargets<AutoCloseable>(budget, (width, height) -> () -> {
            events.add("target");
            throw new IllegalStateException("fixture target");
        }, (target, width, height) -> {});
        assertTrue(targets.prepare(PLAN).isOk());
        assertThrows(RuntimeException.class, () ->
                UiBackdropRetirement.finish(() -> true, () -> events.add("fence"), targets::close));
        assertEquals(List.of("fence", "target", "target", "target"), events);
        assertEquals(PLAN.bytes(), budget.reservedBytes());
        assertEquals(1, budget.snapshot().activeReservations());
    }

    @Test
    void missingCallbacksAreProgrammerErrorsBeforePolling() {
        Runnable unused = () -> fail("must not release");
        assertThrows(NullPointerException.class, () -> UiBackdropRetirement.finish(null, unused, unused));
        assertThrows(NullPointerException.class, () -> UiBackdropRetirement.finish(
                () -> { throw new AssertionError("must not poll"); }, null, unused));
        assertThrows(NullPointerException.class, () -> UiBackdropRetirement.finish(
                () -> { throw new AssertionError("must not poll"); }, unused, null));
    }
}
