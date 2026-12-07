package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiReadinessRetryTest {

    @Test
    void retriesRefusalsAndUnacknowledgedSendsAtExactIntervals() {
        var retry = new UiReadinessRetry(3);
        var calls = new AtomicInteger();
        assertFalse(retry.confirm());
        retry.tick(() -> { calls.incrementAndGet(); return false; });
        assertFalse(retry.confirm());
        retry.tick(() -> { throw new AssertionError(); });
        retry.tick(() -> { throw new AssertionError(); });
        retry.tick(() -> { calls.incrementAndGet(); return true; });
        assertEquals(2, calls.get());
        retry.tick(() -> { throw new AssertionError(); });
        retry.tick(() -> { throw new AssertionError(); });
        retry.tick(() -> { calls.incrementAndGet(); return false; });
        assertEquals(3, calls.get());
        assertTrue(retry.confirm());
        for (int i = 0; i < 10; i++) {
            retry.tick(() -> { throw new AssertionError(); });
        }
        retry.reset();
        assertFalse(retry.confirm());
        retry.tick(() -> { calls.incrementAndGet(); return true; });
        assertEquals(4, calls.get());
        assertTrue(retry.confirm());
    }

    @Test
    void pacesThrownTransportFailuresAndValidatesContracts() {
        assertThrows(IllegalArgumentException.class, () -> new UiReadinessRetry(0));
        assertThrows(IllegalArgumentException.class, () -> new UiReadinessRetry(-1));
        var retry = new UiReadinessRetry(2);
        assertThrows(NullPointerException.class, () -> retry.tick(null));
        assertThrows(IllegalStateException.class, () -> retry.tick(() -> { throw new IllegalStateException(); }));
        assertFalse(retry.confirm());
        retry.tick(() -> { throw new AssertionError(); });
        retry.tick(() -> true);
        assertTrue(retry.confirm());
        retry.reset();
        assertFalse(retry.confirm());
    }

    @Test
    void oneTickIntervalAllowsImmediateNextTickAttempt() {
        var retry = new UiReadinessRetry(1);
        var calls = new AtomicInteger();
        retry.tick(() -> { calls.incrementAndGet(); return false; });
        retry.tick(() -> { calls.incrementAndGet(); return true; });
        assertEquals(2, calls.get());
        assertTrue(retry.confirm());
    }
}
