package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiFeedbackTrackerTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    @Test
    void matchesOnlyLatestSubmittedTicketAndConsumesOnce() {
        var tracker = new UiFeedbackTracker();
        var first = new UiActionFeedback(FIRST, UiActionFeedback.Outcome.STALE);
        var second = new UiActionFeedback(SECOND, UiActionFeedback.Outcome.REJECTED);
        assertEquals(none(), tracker.feedback());
        assertFalse(tracker.accept(first));
        tracker.begin(FIRST);
        assertFalse(tracker.accept(second));
        assertEquals(none(), tracker.feedback());
        assertTrue(tracker.accept(first));
        assertEquals(some(first), tracker.feedback());
        assertFalse(tracker.accept(first));
        assertFalse(tracker.accept(second));
        assertEquals(some(first), tracker.feedback());
        tracker.begin(SECOND);
        assertEquals(none(), tracker.feedback());
        assertFalse(tracker.accept(first));
        assertTrue(tracker.accept(second));
        assertEquals(some(second), tracker.feedback());
    }

    @Test
    void clearingDropsPendingAndDisplayedResult() {
        var tracker = new UiFeedbackTracker();
        var result = new UiActionFeedback(FIRST, UiActionFeedback.Outcome.ACCEPTED);
        tracker.begin(FIRST);
        tracker.clear();
        assertFalse(tracker.accept(result));
        tracker.begin(FIRST);
        assertTrue(tracker.accept(result));
        tracker.clear();
        assertEquals(none(), tracker.feedback());
        assertFalse(tracker.accept(result));
        assertEquals(FIRST, result.ticket());
        assertEquals(UiActionFeedback.Outcome.ACCEPTED, result.outcome());
        assertEquals(4, UiActionFeedback.Outcome.values().length);
        assertThrows(NullPointerException.class, () -> tracker.begin(null));
        assertThrows(NullPointerException.class, () -> tracker.accept(null));
        assertThrows(NullPointerException.class, () -> new UiActionFeedback(null, result.outcome()));
        assertThrows(NullPointerException.class, () -> new UiActionFeedback(FIRST, null));
    }
}
