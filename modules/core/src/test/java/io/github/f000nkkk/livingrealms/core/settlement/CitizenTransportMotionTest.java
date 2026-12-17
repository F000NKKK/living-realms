package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportMotionTest {
    private static final UUID WORKER = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final BlockPoint FROM = new BlockPoint(0, 64, 0);
    private static final BlockPoint TO = new BlockPoint(1, 64, 0);
    private static final CitizenStepMotion MOTION = CitizenStepMotion.between(FROM, TO).ok().toOptional().orElseThrow();

    private static class Driver implements CitizenTransportMotion.Driver {
        boolean valid = true;
        boolean accepts = true;
        boolean commitFailure;
        boolean publicationFailure;
        int commits;
        int samples;
        int interruptions;
        int arrivals;

        @Override public boolean valid(CitizenStepMotion motion, int tick) {
            assertSame(MOTION, motion);
            assertEquals(samples, tick);
            return valid;
        }

        @Override public boolean commit(CitizenStepMotion motion) {
            commits++;
            if (commitFailure) throw new IllegalStateException("unknown commit result");
            return accepts;
        }

        @Override public void publish(CitizenStepMotion.Sample sample) {
            if (publicationFailure) throw new IllegalStateException("native publication failed");
            samples++;
        }

        @Override public void interrupted(CitizenStepMotion motion) {
            interruptions++;
        }

        @Override public void arrived(CitizenStepMotion motion) {
            arrivals++;
        }
    }

    private static CitizenTransportMotion begin(CitizenMotionReservations table, Driver driver) {
        return CitizenTransportMotion.begin(table, WORKER, WORLD, MOTION, driver).orElseThrow();
    }

    @Test
    void holdsSharedCorridorUntilFinalCommitAndNativeArrival() {
        var table = new CitizenMotionReservations();
        var driver = new Driver();
        try (var step = begin(table, driver)) {
            assertTrue(table.covers(WORLD, FROM));
            assertTrue(table.acquire(OTHER, WORLD, MOTION).isErr());
            for (int i = 1; i < CitizenStepMotion.TICKS; i++) {
                assertEquals(CitizenTransportMotion.Status.MOVING, step.advance());
                assertEquals(0, driver.commits);
            }
            assertEquals(CitizenTransportMotion.Status.ARRIVED, step.advance());
            assertEquals(1, driver.commits);
            assertEquals(CitizenStepMotion.TICKS, driver.samples);
            assertEquals(1, driver.arrivals);
            assertEquals(CitizenTransportMotion.Status.ARRIVED, step.advance());
            assertEquals(0, driver.interruptions);
            assertFalse(table.covers(WORLD, FROM));
        }
    }

    @Test
    void lostAuthorityAndCloseDoNotCommitOrLeakReservations() {
        var table = new CitizenMotionReservations();
        var driver = new Driver();
        driver.valid = false;
        assertTrue(CitizenTransportMotion.begin(table, WORKER, WORLD, MOTION, driver).isEmpty());
        driver.valid = true;
        try (var step = begin(table, driver)) {
            assertEquals(CitizenTransportMotion.Status.MOVING, step.advance());
            driver.valid = false;
            assertEquals(CitizenTransportMotion.Status.INTERRUPTED, step.advance());
            assertEquals(1, driver.interruptions);
            assertEquals(0, driver.commits);
            assertFalse(table.covers(WORLD, FROM));
        }
        var fresh = new Driver();
        try (var step = begin(table, fresh)) {
            assertTrue(table.covers(WORLD, FROM));
        }
        assertEquals(1, fresh.interruptions);
        assertFalse(table.covers(WORLD, FROM));
    }

    @Test
    void rejectedCommitReturnsToStartingRestWithoutPublishingLastSample() {
        var table = new CitizenMotionReservations();
        var driver = new Driver();
        driver.accepts = false;
        try (var step = begin(table, driver)) {
            for (int i = 1; i < CitizenStepMotion.TICKS; i++) step.advance();
            assertEquals(CitizenTransportMotion.Status.INTERRUPTED, step.advance());
            assertEquals(CitizenStepMotion.TICKS - 1, driver.samples);
            assertEquals(1, driver.commits);
            assertEquals(1, driver.interruptions);
            assertEquals(0, driver.arrivals);
            assertFalse(table.covers(WORLD, FROM));
        }
    }

    @Test
    void ambiguousCommitOrCommittedNativeFailureNeverBlindlyRollsBack() {
        for (boolean commitFailure : new boolean[]{true, false}) {
            var table = new CitizenMotionReservations();
            var driver = new Driver();
            try (var step = begin(table, driver)) {
                for (int i = 1; i < CitizenStepMotion.TICKS; i++) step.advance();
                driver.commitFailure = commitFailure;
                driver.publicationFailure = !commitFailure;
                assertThrows(IllegalStateException.class, step::advance);
                assertEquals(commitFailure ? CitizenTransportMotion.Status.COMMIT_UNCERTAIN
                        : CitizenTransportMotion.Status.COMMITTED_NEEDS_PROJECTION, step.status());
                assertEquals(0, driver.interruptions);
                assertEquals(1, driver.commits);
                assertFalse(table.covers(WORLD, FROM));
            }
        }
    }

    @Test
    void nativeFailureBeforeCommitInterruptsAndReleasesCorridor() {
        var table = new CitizenMotionReservations();
        var driver = new Driver();
        driver.publicationFailure = true;
        try (var step = begin(table, driver)) {
            assertThrows(IllegalStateException.class, step::advance);
            assertEquals(CitizenTransportMotion.Status.INTERRUPTED, step.status());
            assertEquals(0, driver.commits);
            assertEquals(1, driver.interruptions);
            assertFalse(table.covers(WORLD, FROM));
        }
    }

    @Test
    void interruptionPreservesOriginalFailureAndReleasesCorridor() {
        for (boolean sameFailure : new boolean[]{true, false}) {
            var table = new CitizenMotionReservations();
            var primary = new IllegalStateException("publication failed");
            var secondary = sameFailure ? primary : new IllegalStateException("return failed");
            var driver = new Driver() {
                @Override public void publish(CitizenStepMotion.Sample sample) { throw primary; }
                @Override public void interrupted(CitizenStepMotion motion) {
                    super.interrupted(motion);
                    throw secondary;
                }
            };
            try (var step = begin(table, driver)) {
                assertSame(primary, assertThrows(IllegalStateException.class, step::advance));
                assertArrayEquals(sameFailure ? new Throwable[0] : new Throwable[]{secondary},
                        primary.getSuppressed());
                assertEquals(CitizenTransportMotion.Status.INTERRUPTED, step.status());
                assertEquals(1, driver.interruptions);
                assertEquals(0, driver.commits);
                assertFalse(table.covers(WORLD, FROM));
            }
            try (var retry = begin(table, new Driver())) {
                assertTrue(table.covers(WORLD, FROM));
            }
            assertFalse(table.covers(WORLD, FROM));
        }
    }

    @Test
    void terrainAndScaffoldStepsAreRejectedBeforeNativeAdmission() {
        var table = new CitizenMotionReservations();
        var driver = new Driver() {
            @Override public boolean valid(CitizenStepMotion motion, int tick) {
                fail("unsupported transport geometry reached native admission");
                return true;
            }
        };
        var rest = new CitizenPosition.Rest(FROM, 0);
        var terrain = CitizenStepMotion.onTerrain(rest, new CitizenPosition.Rest(TO, 512))
                .ok().toOptional().orElseThrow();
        var scaffold = CitizenStepMotion.onScaffold(rest,
                new CitizenPosition.Rest(new BlockPoint(0, 65, 0), 0)).ok().toOptional().orElseThrow();
        assertTrue(CitizenTransportMotion.begin(table, WORKER, WORLD, terrain, driver).isEmpty());
        assertTrue(CitizenTransportMotion.begin(table, WORKER, WORLD, scaffold, driver).isEmpty());
        assertFalse(table.covers(WORLD, FROM));
    }

    @Test
    void failedInterruptionAfterAuthorityLossIsNotRetriedInsideCatch() {
        var table = new CitizenMotionReservations();
        var failure = new IllegalStateException("safe restoration unavailable");
        var driver = new Driver() {
            @Override public void interrupted(CitizenStepMotion motion) {
                super.interrupted(motion);
                throw failure;
            }
        };
        try (var step = begin(table, driver)) {
            driver.valid = false;
            assertSame(failure, assertThrows(IllegalStateException.class, step::advance));
            assertEquals(CitizenTransportMotion.Status.INTERRUPTED, step.status());
            assertEquals(1, driver.interruptions);
            assertEquals(0, driver.commits);
            assertFalse(table.covers(WORLD, FROM));
        }
    }

    @Test
    void foreignThreadCannotAdvanceInspectOrCloseOwnerMotion() throws Exception {
        var table = new CitizenMotionReservations();
        var driver = new Driver();
        try (var step = begin(table, driver)) {
            var task = new java.util.concurrent.FutureTask<Void>(() -> {
                assertThrows(IllegalStateException.class, step::advance);
                assertThrows(IllegalStateException.class, step::status);
                assertThrows(IllegalStateException.class, step::close);
                return null;
            });
            var thread = new Thread(task, "foreign-motion-test");
            thread.setDaemon(true);
            thread.start();
            task.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(CitizenTransportMotion.Status.MOVING, step.status());
            assertEquals(0, driver.interruptions);
            assertEquals(0, driver.samples);
            assertTrue(table.covers(WORLD, FROM));
        }
        assertEquals(1, driver.interruptions);
        assertFalse(table.covers(WORLD, FROM));
    }
}
