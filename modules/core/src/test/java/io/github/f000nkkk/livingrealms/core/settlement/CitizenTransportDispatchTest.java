package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportDispatchTest {
    private static final UUID HOME = new UUID(0, 100);
    private static final UUID WORKER = new UUID(0, 90);
    private static final BlockPoint START = new BlockPoint(-2, 64, 0);
    private static final BlockPoint SOURCE = new BlockPoint(0, 64, 0);
    private static final BlockPoint DESTINATION = new BlockPoint(4, 64, 0);
    private static final BlockPoint SOURCE_BERTH = new BlockPoint(-1, 64, 0);
    private static final BlockPoint DESTINATION_BERTH = new BlockPoint(3, 64, 0);
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-8, 63, -8), new BlockPoint(8, 66, 8));
    private static final CitizenTransportDispatch.Capacity CAPACITY = new CitizenTransportDispatch.Capacity(128, 128, 128);
    private static final CitizenPathSearch.Reader PASSABLE = (from, to) ->
            from.y() == to.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;

    private static CitizenPosition.State worker(UUID settlement, long birth) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(WORKER, settlement), some(START),
                none(), some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, birth)));
    }

    private static CitizenTransportOrders domain() {
        var orders = new CitizenTransportOrders();
        assertTrue(orders.submit(new CitizenTransportOrders.Order(new UUID(0, 1), new UUID(0, 2), HOME,
                new NamespacedId("minecraft", "overworld"), SOURCE, DESTINATION,
                new NamespacedId("minecraft", "wheat"), 65, CitizenTransportOrders.Priority.NORMAL)));
        return orders;
    }

    @Test
    void plansBothLegsWithoutAssigningOrReserving() {
        var orders = domain();
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var budget = new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES);
        var proposal = CitizenTransportDispatch.inspect(orders, queued, TERRITORY,
                worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR), 0, false, SOURCE_BERTH, DESTINATION_BERTH,
                CAPACITY, budget, PASSABLE, PASSABLE).ok().toOptional().orElseThrow();
        assertSame(queued, proposal.queued());
        assertEquals(WORKER, proposal.worker());
        assertEquals(START, proposal.sourceRoute().expected());
        assertEquals(SOURCE_BERTH, proposal.sourceRoute().goal());
        assertEquals(SOURCE_BERTH, proposal.destinationRoute().expected());
        assertEquals(DESTINATION_BERTH, proposal.destinationRoute().goal());
        assertSame(queued, orders.current(queued.order().id()).orElseThrow());
        assertFalse(orders.ownsWorker(WORKER));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsUnavailableWorkerAndInsufficientCapacityBeforeRouteSearch() {
        var orders = domain();
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var budget = new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES);
        CitizenPathSearch.Reader unused = (from, to) -> fail("route reader invoked before eligibility");
        var adult = worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR);
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, true,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, budget, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.UNAVAILABLE_WORKER::equals));
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, worker(HOME, 0), 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, budget, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.UNAVAILABLE_WORKER::equals));
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, new CitizenTransportDispatch.Capacity(128, 128, 64),
                budget, unused, unused).isErrAnd(CitizenTransportDispatch.Failure.INSUFFICIENT_CAPACITY::equals));
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE, DESTINATION_BERTH, CAPACITY, budget, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));
        assertTrue(orders.cancelQueued(queued));
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, budget, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.STALE_ORDER::equals));
    }

    @Test
    void blockedDestinationAndMissingScratchLeaveOrderQueued() {
        var orders = domain();
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var budget = new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES);
        var adult = worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR);
        var calls = new AtomicInteger();
        CitizenPathSearch.Reader unavailable = (from, to) -> {
            calls.incrementAndGet();
            return CitizenPathSearch.Edge.UNAVAILABLE;
        };
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, budget, PASSABLE, unavailable)
                .isErrAnd(CitizenTransportDispatch.Failure.DESTINATION_ROUTE::equals));
        assertTrue(calls.get() > 0);
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, new MemoryBudget(0), PASSABLE, PASSABLE)
                .isErrAnd(CitizenTransportDispatch.Failure.SOURCE_ROUTE::equals));
        assertSame(queued, orders.current(queued.order().id()).orElseThrow());
        assertFalse(orders.ownsWorker(WORKER));
        assertEquals(0, budget.reservedBytes());
    }
}
