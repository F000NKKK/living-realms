package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.StorageDiscovery.Observation.*;
import static org.junit.jupiter.api.Assertions.*;

final class StorageDiscoverySessionTest {

    private static SpatialZone zone(int length, long revision) {
        return new SpatialZone(new UUID(0, 1), new UUID(0, 2),
                new ZoneDefinition(new NamespacedId("minecraft", "overworld"), new NamespacedId("test", "storage"),
                        new Cuboid(new BlockPoint(-5, 64, -3), new BlockPoint(length - 6, 64, -3))),
                new Revision(revision), new Revision(1), new Revision(revision));
    }

    @Test
    void commitsSequentialPagesAndDetachesOnlyCompleteResult() {
        var zone = zone(3, 2);
        var budget = new MemoryBudget(StorageDiscoverySession.RESERVED_BYTES);
        StorageDiscoverySession.Completed result;
        try (var session = StorageDiscoverySession.create(zone, budget).ok().toOptional().orElseThrow()) {
            assertEquals(768, budget.reservedBytes());
            assertEquals(new StorageDiscoverySession.Progress(0, 3, 0), session.progress());
            assertTrue(session.completed(zone::equals).isErrAnd(StorageDiscoverySession.Admission.INCOMPLETE::equals));
            assertEquals(new StorageDiscoverySession.Progress(2, 3, 1),
                    session.advance(2, zone::equals, point -> point.x() == -5 ? CANDIDATE : OTHER)
                            .ok().toOptional().orElseThrow());
            assertEquals(new StorageDiscoverySession.Progress(3, 3, 2),
                    session.advance(2, zone::equals, ignored -> CANDIDATE).ok().toOptional().orElseThrow());
            assertTrue(session.advance(1, zone::equals, point -> fail("completed scan"))
                    .isErrAnd(StorageDiscoverySession.Admission.COMPLETE::equals));
            assertTrue(session.completed(zone(3, 3)::equals).isErrAnd(StorageDiscoverySession.Admission.STALE::equals));
            result = session.completed(zone::equals).ok().toOptional().orElseThrow();
        }
        assertEquals(zone, result.zone());
        assertEquals(List.of(new BlockPoint(-5, 64, -3), new BlockPoint(-3, 64, -3)), result.candidates());
        assertThrows(UnsupportedOperationException.class, () -> result.candidates().clear());
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void refusesStaleAndUnavailablePagesWithoutPublishingPartialProgress() {
        var zone = zone(3, 2);
        var budget = new MemoryBudget(StorageDiscoverySession.RESERVED_BYTES);
        try (var session = StorageDiscoverySession.create(zone, budget).ok().toOptional().orElseThrow()) {
            assertTrue(session.advance(1, zone(3, 3)::equals, point -> fail("stale scan"))
                    .isErrAnd(StorageDiscoverySession.Admission.STALE::equals));
            var checks = new AtomicInteger();
            assertTrue(session.advance(2, ignored -> checks.incrementAndGet() == 1, ignored -> CANDIDATE)
                    .isErrAnd(StorageDiscoverySession.Admission.STALE::equals));
            assertEquals(2, checks.get());
            assertTrue(session.advance(3, zone::equals, point -> point.x() == -4 ? UNAVAILABLE : CANDIDATE)
                    .isErrAnd(error -> error instanceof StorageDiscoverySession.ScanRejected));
            assertTrue(session.advance(0, zone::equals, point -> fail("invalid quota"))
                    .isErrAnd(error -> error instanceof StorageDiscoverySession.ScanRejected));
            assertEquals(new StorageDiscoverySession.Progress(0, 3, 0), session.progress());
            assertThrows(IllegalStateException.class, () -> session.advance(1, zone::equals, point -> {
                session.progress();
                return OTHER;
            }));
            assertThrows(IllegalStateException.class, () -> session.advance(1, zone::equals, point -> {
                session.close();
                return OTHER;
            }));
            assertThrows(IllegalStateException.class, () -> session.completed(ignored -> {
                session.progress();
                return true;
            }));
            assertEquals(new StorageDiscoverySession.Progress(3, 3, 0),
                    session.advance(3, zone::equals, ignored -> OTHER).ok().toOptional().orElseThrow());
            assertTrue(session.completed(zone::equals).ok().toOptional().orElseThrow().candidates().isEmpty());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void exactCandidateCapacityAndOverflowAreTransactional() {
        int limit = StorageDiscoverySession.MAX_SOURCES;
        var zone = zone(limit + 1, 2);
        var budget = new MemoryBudget(StorageDiscoverySession.RESERVED_BYTES);
        try (var session = StorageDiscoverySession.create(zone, budget).ok().toOptional().orElseThrow()) {
            assertTrue(session.advance(limit + 1, zone::equals, ignored -> CANDIDATE)
                    .isErrAnd(StorageDiscoverySession.Admission.CAPACITY::equals));
            assertEquals(new StorageDiscoverySession.Progress(0, limit + 1, 0), session.progress());
            assertEquals(new StorageDiscoverySession.Progress(limit, limit + 1, limit),
                    session.advance(limit, zone::equals, ignored -> CANDIDATE).ok().toOptional().orElseThrow());
            assertTrue(session.advance(1, zone::equals, ignored -> CANDIDATE)
                    .isErrAnd(StorageDiscoverySession.Admission.CAPACITY::equals));
            assertEquals(new StorageDiscoverySession.Progress(limit, limit + 1, limit), session.progress());
            assertTrue(session.advance(1, zone::equals, ignored -> OTHER).isOk());
            assertEquals(limit, session.completed(zone::equals).ok().toOptional().orElseThrow().candidates().size());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void admissionOwnerAndCloseReleaseMemory() throws InterruptedException {
        var zone = zone(1, 2);
        var denied = new MemoryBudget(StorageDiscoverySession.RESERVED_BYTES - 1);
        assertTrue(StorageDiscoverySession.create(zone, denied)
                .isErrAnd(error -> error instanceof StorageDiscoverySession.MemoryRejected));
        assertEquals(0, denied.reservedBytes());
        assertTrue(StorageDiscoverySession.create(zone(StorageDiscovery.MAX_VOLUME + 1, 2), denied)
                .isErrAnd(StorageDiscoverySession.Admission.VOLUME::equals));
        assertThrows(NullPointerException.class, () -> StorageDiscoverySession.create(null, denied));
        assertThrows(NullPointerException.class, () -> StorageDiscoverySession.create(zone, null));
        var budget = new MemoryBudget(StorageDiscoverySession.RESERVED_BYTES);
        var session = StorageDiscoverySession.create(zone, budget).ok().toOptional().orElseThrow();
        try (session) {
            var failure = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try {
                    session.progress();
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(WrongThreadException.class, failure.get());
            assertThrows(NullPointerException.class, () -> session.advance(1, null, ignored -> OTHER));
            assertThrows(NullPointerException.class, () -> session.advance(1, zone::equals, null));
            assertThrows(NullPointerException.class, () -> session.completed(null));
        }
        session.close();
        assertThrows(IllegalStateException.class, session::progress);
        assertEquals(0, budget.reservedBytes());
    }
}
