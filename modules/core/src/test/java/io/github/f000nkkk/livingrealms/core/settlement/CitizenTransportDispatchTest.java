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

    @Test
    void rejectsEachCapacityFieldAndInvalidClockWithoutReadingRoutes() {
        for (int[] v : new int[][]{{-1, 1, 1}, {1, -1, 1}, {1, 1, -1}}) {
            assertThrows(IllegalArgumentException.class, () -> new CitizenTransportDispatch.Capacity(v[0], v[1], v[2]));
        }
        var orders = domain();
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var adult = worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR);
        var memory = new MemoryBudget(0);
        CitizenPathSearch.Reader unused = (from, to) -> fail("Unexpected route read");
        for (var capacity : java.util.List.of(new CitizenTransportDispatch.Capacity(64, 65, 65),
                new CitizenTransportDispatch.Capacity(65, 64, 65), new CitizenTransportDispatch.Capacity(65, 65, 64))) {
            assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                    SOURCE_BERTH, DESTINATION_BERTH, capacity, memory, unused, unused)
                    .isErrAnd(CitizenTransportDispatch.Failure.INSUFFICIENT_CAPACITY::equals));
        }
        assertThrows(IllegalArgumentException.class, () -> CitizenTransportDispatch.inspect(orders, queued,
                TERRITORY, adult, -1, false, SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, memory, unused, unused));
        assertTrue(CitizenTransportDispatch.inspect(orders, null, TERRITORY, adult, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.STALE_ORDER::equals));
        assertSame(queued, orders.current(queued.order().id()).orElseThrow());
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void rejectsInvalidBerthsTerritoryAndEveryUnavailableWorkerShape() {
        var orders = domain();
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var adult = worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR);
        var memory = new MemoryBudget(0);
        CitizenPathSearch.Reader unused = (from, to) -> fail("Unexpected route read");
        var identity = adult.identity();
        for (var state : java.util.List.of(worker(new UUID(0, 999), -25L * CitizenLifeProfile.DAYS_PER_YEAR),
                new CitizenPosition.State(identity, none(), none(), adult.life()),
                new CitizenPosition.State(identity, some(new BlockPoint(9, 64, 0)), none(), adult.life()),
                new CitizenPosition.State(identity, some(START), none(), adult.life(), none(), 1),
                new CitizenPosition.State(identity, some(START), none(), none()))) {
            assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, state, 0, false,
                    SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, memory, unused, unused)
                    .isErrAnd(CitizenTransportDispatch.Failure.UNAVAILABLE_WORKER::equals));
        }
        for (var berth : java.util.Arrays.asList(null, new BlockPoint(-9, 64, 0),
                new BlockPoint(-1, 63, 0), new BlockPoint(-1, 66, 0),
                new BlockPoint(4, 64, 1), new BlockPoint(-1, 65, 1))) {
            assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                    berth, DESTINATION_BERTH, CAPACITY, memory, unused, unused)
                    .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));
        }
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE_BERTH, null, CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));
        for (var bounds : java.util.List.of(
                new Cuboid(new BlockPoint(1, 63, -8), new BlockPoint(8, 66, 8)),
                new Cuboid(new BlockPoint(-8, 63, -8), new BlockPoint(2, 66, 8)))) {
            assertTrue(CitizenTransportDispatch.inspect(orders, queued, bounds, adult, 0, false,
                    SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, memory, unused, unused)
                    .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));
        }
        assertFalse(orders.ownsWorker(WORKER));
    }

    @Test
    void touchingEndpointsCannotServeAsBerthsAndArrivedLegNeedsNoSearch() {
        var orders = new CitizenTransportOrders();
        var order = new CitizenTransportOrders.Order(new UUID(0, 1), new UUID(0, 2), HOME,
                new NamespacedId("minecraft", "overworld"), SOURCE, new BlockPoint(1, 64, 0),
                new NamespacedId("minecraft", "wheat"), 1, CitizenTransportOrders.Priority.NORMAL);
        assertTrue(orders.submit(order));
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var adult = worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR);
        var memory = new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES);
        CitizenPathSearch.Reader unused = (from, to) -> fail("Unexpected route read");
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                order.destination(), new BlockPoint(2, 64, 0), CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, adult, 0, false,
                SOURCE_BERTH, SOURCE, CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));

        orders = domain();
        queued = orders.nextDispatchCandidate().orElseThrow();
        var arrived = new CitizenPosition.State(adult.identity(), some(SOURCE_BERTH), none(), adult.life());
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, TERRITORY, arrived, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, memory, unused, PASSABLE).isOk());
        var assigned = orders.assign(queued.order().id(), WORKER, 128, 128, 128).orElseThrow();
        assertTrue(CitizenTransportDispatch.inspect(orders, assigned, TERRITORY, arrived, 0, false,
                SOURCE_BERTH, DESTINATION_BERTH, CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.STALE_ORDER::equals));
        var second = new CitizenTransportOrders.Order(new UUID(0, 3), queued.order().kingdom(), HOME,
                queued.order().dimension(), new BlockPoint(0, 64, 2), new BlockPoint(4, 64, 2),
                queued.order().resource(), 1, CitizenTransportOrders.Priority.NORMAL);
        assertTrue(orders.submit(second));
        var next = orders.nextDispatchCandidate().orElseThrow();
        assertTrue(CitizenTransportDispatch.inspect(orders, next, TERRITORY, arrived, 0, false,
                new BlockPoint(-1, 64, 2), new BlockPoint(3, 64, 2), CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.UNAVAILABLE_WORKER::equals));
        assertTrue(orders.ownsWorker(WORKER));
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void horizontallyAdjacentBerthStillRequiresVerticalReach() {
        var orders = domain();
        var queued = orders.nextDispatchCandidate().orElseThrow();
        var adult = worker(HOME, -25L * CitizenLifeProfile.DAYS_PER_YEAR);
        var bounds = new Cuboid(new BlockPoint(-8, 60, -8), new BlockPoint(8, 70, 8));
        var memory = new MemoryBudget(0);
        CitizenPathSearch.Reader unused = (from, to) -> fail("Invalid vertical berth must not read terrain");
        assertTrue(CitizenTransportDispatch.inspect(orders, queued, bounds, adult, 0, false,
                new BlockPoint(-1, 66, 0), DESTINATION_BERTH, CAPACITY, memory, unused, unused)
                .isErrAnd(CitizenTransportDispatch.Failure.INVALID_BERTH::equals));
        assertSame(queued, orders.current(queued.order().id()).orElseThrow());
        assertFalse(orders.ownsWorker(WORKER));
        assertEquals(0, memory.reservedBytes());
    }
}
