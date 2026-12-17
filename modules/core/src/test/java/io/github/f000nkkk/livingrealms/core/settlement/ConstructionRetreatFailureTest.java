package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ConstructionRetreatFailureTest {
    private static final BlockPoint START = new BlockPoint(0, 1, 0);
    private static final BlockPoint GOAL = new BlockPoint(2, 1, 0);
    private static final Cuboid AREA = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 2, 0));

    @Test
    void failedClockDuringConstructionReleasesAdmission() {
        var budget = new MemoryBudget(4096);
        var failure = new IllegalStateException("clock failed");
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> ConstructionRetreatSnapshot.start(AREA, START, GOAL, 1, budget,
                        () -> { throw failure; })));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void refusesAdmissionAndScratchSeparatelyWithoutLeaking() {
        var clock = new AtomicLong();
        var insufficient = new MemoryBudget(514);
        assertTrue(ConstructionRetreatSnapshot.start(AREA, START, GOAL, 1, insufficient,
                clock::get).toOptional().isEmpty());
        assertEquals(0, insufficient.reservedBytes());

        var budget = new MemoryBudget(515);
        try (var snapshot = ConstructionRetreatSnapshot.start(AREA, START, GOAL, 1, budget,
                clock::get).toOptional().orElseThrow()) {
            assertTrue(snapshot.capture(point -> true));
            assertTrue(snapshot.hasWalkableEndpoints());
            assertEquals(List.of(), snapshot.solve());
            assertEquals(515, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void expiryAndCancellationRefuseFurtherTerrainReadsAndRoutes() {
        var clock = new AtomicLong();
        var budget = new MemoryBudget(4096);
        try (var snapshot = ConstructionRetreatSnapshot.start(AREA, START, GOAL, 97, budget,
                clock::get).toOptional().orElseThrow()) {
            clock.set(5_999_999_999L);
            assertFalse(snapshot.expired());
            clock.incrementAndGet();
            assertTrue(snapshot.expired());
            assertFalse(snapshot.capture(point -> { fail("expired terrain capture"); return true; }));
            assertEquals(List.of(), snapshot.solve());
        }
        clock.set(0);
        try (var snapshot = ConstructionRetreatSnapshot.start(AREA, START, GOAL, 1, budget,
                clock::get).toOptional().orElseThrow()) {
            assertTrue(snapshot.capture(point -> true));
            assertEquals(List.of(START, new BlockPoint(1, 1, 0), GOAL), snapshot.solve());
            snapshot.cancel();
            assertTrue(snapshot.expired());
            assertEquals(List.of(), snapshot.solve());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void sameEndpointIsCapturedOnceAndProducesStationaryWitness() {
        var clock = new AtomicLong();
        var budget = new MemoryBudget(4096);
        var cell = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(0, 2, 0));
        var reads = new AtomicLong();
        try (var snapshot = ConstructionRetreatSnapshot.startWalk(cell,
                new CitizenRouteTask(START, START, 0), budget, clock::get).toOptional().orElseThrow()) {
            assertTrue(snapshot.capture(point -> {
                assertEquals(START, point);
                reads.incrementAndGet();
                return true;
            }));
            assertEquals(1, reads.get());
            assertEquals(List.of(START), snapshot.solve());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
