package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyMapTransferTest {

    @Test
    void successfulPublicationTransfersOwnershipWithoutRelease() {
        var releases = new AtomicInteger();
        var resource = new Object();
        assertSame(resource, SurveyMapTransfer.retain(resource, value -> value,
                value -> releases.incrementAndGet()));
        assertEquals(0, releases.get());
    }

    @Test
    void failedPublicationReleasesExactlyOnceAndPreservesFailure() {
        var releases = new AtomicInteger();
        var resource = new Object();
        var failure = new IllegalStateException("publication");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                SurveyMapTransfer.retain(resource, value -> { throw failure; }, value -> {
                    assertSame(resource, value);
                    releases.incrementAndGet();
                })));
        assertEquals(1, releases.get());
        assertEquals(0, failure.getSuppressed().length);
    }

    @Test
    void cleanupFailureIsSuppressedWithoutSelfSuppression() {
        var resource = new Object();
        var failure = new AssertionError("publication");
        var cleanup = new AssertionError("cleanup");
        assertSame(failure, assertThrows(AssertionError.class, () ->
                SurveyMapTransfer.retain(resource, value -> { throw failure; },
                        value -> { throw cleanup; })));
        assertArrayEquals(new Throwable[] {cleanup}, failure.getSuppressed());
        var shared = new IllegalStateException("shared");
        assertSame(shared, assertThrows(IllegalStateException.class, () ->
                SurveyMapTransfer.retain(resource, value -> { throw shared; },
                        value -> { throw shared; })));
        assertEquals(0, shared.getSuppressed().length);
    }
}
