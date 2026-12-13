package io.github.f000nkkk.livingrealms.platform.runtime;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.runtime.DiagnosticRateLimit.Source.*;
import static org.junit.jupiter.api.Assertions.*;

class DiagnosticRateLimitTest {
    @Test
    void theFirstWarningIsImmediateAndOtherSourcesDoNotConsumeItsWindow() {
        var quota = new DiagnosticRateLimit();
        long interval = Duration.ofMinutes(1).toNanos();
        long start = -interval;
        assertTrue(quota.allow(STEP, start));
        assertFalse(quota.allow(STEP, start));
        assertTrue(quota.allow(CLEANUP, start));
        assertFalse(quota.allow(STEP, start + interval - 1));
        assertTrue(quota.allow(STEP, start + interval));
        assertFalse(quota.allow(STEP, start + interval));
        assertTrue(quota.allow(STEP, start + 2 * interval));
    }

    @Test
    void onlyOneConcurrentWarningIsAdmitted() throws InterruptedException {
        var quota = new DiagnosticRateLimit();
        var go = new CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var results = IntStream.range(0, 64).mapToObj(i -> pool.submit(() -> {
                go.await();
                return quota.allow(AUTOSAVE, 0);
            })).toList();
            go.countDown();
            int admitted = 0;
            for (var result : results) {
                try {
                    if (result.get()) admitted++;
                } catch (java.util.concurrent.ExecutionException error) {
                    fail(error);
                }
            }
            assertEquals(1, admitted);
        }
    }

    @Test
    void publicClockEntryAdmitsFirstWarningForEverySource() {
        var quota = new DiagnosticRateLimit();
        for (var source : DiagnosticRateLimit.Source.values()) {
            assertTrue(quota.allow(source));
        }
    }
}
