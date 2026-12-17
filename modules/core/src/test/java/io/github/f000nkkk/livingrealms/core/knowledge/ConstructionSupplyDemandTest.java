package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConstructionSupplyDemandTest {
    private static final ConstructionSupplyDemand.Scope SCOPE = new ConstructionSupplyDemand.Scope(
            new UUID(0, 1), new UUID(0, 2), new Revision(3L), new NamespacedId("minecraft", "overworld"),
            new BlockPoint(-5, 64, 18), new NamespacedId("minecraft", "cobblestone"));

    @Test
    void roundsTenPercentUpOnOnlyTheShortage() {
        check(quote(200, 200, 0, none()), 0, 0, 0);
        check(quote(200, 199, 0, none()), 1, 1, 2);
        check(quote(200, 190, 0, none()), 10, 1, 11);
        check(quote(200, 189, 0, none()), 11, 2, 13);
        check(quote(200, 180, 0, none()), 20, 2, 22);
    }

    @Test
    void countsAssignedWorkAndDoesNotInflateTheBufferThroughDelivery() {
        var request = quote(170, 140, 0, none());
        check(request, 30, 3, 33);
        check(quote(170, 140, 33, some(request)), 30, 3, 0);
        check(quote(170, 150, 23, some(request)), 20, 3, 0);
        // Builder uses five units and also tightens the amount still required.
        check(quote(165, 145, 23, some(request)), 20, 3, 0);
        check(quote(165, 165, 0, some(request)), 0, 3, 3);
        check(quote(165, 168, 0, some(request)), 0, 3, 0);
        // A cancelled or failed assignment is no longer counted as in-flight.
        check(quote(170, 150, 17, some(request)), 20, 3, 6);
    }

    @Test
    void emptyDepotCanDriveTheFirstDeliveryAndPaidPlacementWithoutInflatingDemand() {
        var initial = quote(20, 0, 0, none());
        check(initial, 20, 2, 22);
        var mining = quote(20, 0, 1, some(initial));
        check(mining, 20, 2, 21);
        var delivered = quote(20, 1, 0, some(mining));
        check(delivered, 19, 2, 21);
        check(quote(19, 0, 0, some(delivered)), 19, 2, 21);
    }

    @Test
    void growsOnARealLargerShortageAndStopsIssuingWorkOnCompletion() {
        var first = quote(100, 90, 0, none());
        check(quote(100, 79, 11, some(first)), 21, 3, 13);
        check(quote(100, 79, 48, some(first)), 21, 3, 0);
        check(ConstructionSupplyDemand.reconcile(SCOPE, 0, none(), 0, some(first))
                .ok().toOptional().orElseThrow(), 0, 0, 0);
    }

    @Test
    void refusesInvalidObservationsAndCannotReuseAStaleDepotOrApproval() {
        int max = PlacementMaterialAvailability.MAX_TOTAL_DEMAND;
        assertTrue(ConstructionSupplyDemand.reconcile(SCOPE, 1, none(), 0, none())
                .isErrAnd(ConstructionSupplyDemand.Failure.UNKNOWN_STOCK::equals));
        for (int[] invalid : new int[][]{{-1, 0, 0}, {max + 1, 0, 0}, {1, -1, 0},
                {1, 0, -1}, {1, 0, Integer.MAX_VALUE}}) {
            assertTrue(ConstructionSupplyDemand.reconcile(SCOPE, invalid[0], some(invalid[1]), invalid[2], none())
                    .isErrAnd(ConstructionSupplyDemand.Failure.INVALID_COUNT::equals));
        }
        check(quote(max, Integer.MAX_VALUE, max, none()), 0, 0, 0);
        check(quote(max, 0, 0, none()), max, Math.ceilDiv(max, 10), max + Math.ceilDiv(max, 10));
        var request = quote(1, 0, 0, none());
        var changed = new ConstructionSupplyDemand.Scope(SCOPE.order(), SCOPE.settlement(), new Revision(4L),
                SCOPE.dimension(), SCOPE.depot(), SCOPE.item());
        assertTrue(ConstructionSupplyDemand.reconcile(changed, 1, some(0), 0, some(request))
                .isErrAnd(ConstructionSupplyDemand.Failure.STALE_SCOPE::equals));
        assertEquals(SCOPE, request.scope());
    }

    private static ConstructionSupplyDemand quote(int remaining, int stock, int outstanding,
            Option<ConstructionSupplyDemand> previous) {
        return ConstructionSupplyDemand.reconcile(SCOPE, remaining, some(stock), outstanding, previous)
                .ok().toOptional().orElseThrow();
    }

    private static void check(ConstructionSupplyDemand quote, int missing, int buffer, int dispatch) {
        assertEquals(missing, quote.missing());
        assertEquals(buffer, quote.buffer());
        assertEquals(dispatch, quote.dispatch());
    }
}
