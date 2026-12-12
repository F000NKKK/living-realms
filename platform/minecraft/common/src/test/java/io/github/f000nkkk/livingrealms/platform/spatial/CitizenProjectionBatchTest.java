package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.Rest;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenProjectionBatchTest {

    private static final UUID SETTLEMENT = new UUID(0, 100);
    private static final UUID FOREIGN = new UUID(0, 101);

    private static CitizenPosition.State row(int id) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, id), SETTLEMENT),
                some(new BlockPoint(id, 64, 0)));
    }

    private static final class Host implements CitizenProjectionBatch.Adapter {
        private final Set<UUID> nativeIds = new HashSet<>();
        private final List<UUID> queries = new ArrayList<>();
        private int siteChecks;
        private int attempts;
        private int measuredOffset;
        private Rest createdRest;

        @Override
        public CitizenProjectionBatch.Identity identity(UUID citizen, UUID settlement, Rest rest) {
            assertEquals(SETTLEMENT, settlement);
            assertEquals(citizen.getLeastSignificantBits(), rest.point().x());
            queries.add(citizen);
            if (nativeIds.contains(citizen)) {
                return CitizenProjectionBatch.Identity.MATCHING;
            }
            if (rest.point().x() == 2) {
                return CitizenProjectionBatch.Identity.CONFLICT;
            }
            if (rest.point().x() == 3) {
                return CitizenProjectionBatch.Identity.UNKNOWN;
            }
            return CitizenProjectionBatch.Identity.ABSENT;
        }

        @Override
        public CitizenProjectionBatch.Site site(UUID settlement, Rest rest) {
            assertEquals(SETTLEMENT, settlement);
            siteChecks++;
            if (rest.offset() != measuredOffset) return CitizenProjectionBatch.Site.BLOCKED;
            return switch (rest.point().x()) {
                case 4 -> CitizenProjectionBatch.Site.BLOCKED;
                case 5 -> CitizenProjectionBatch.Site.UNAVAILABLE;
                default -> CitizenProjectionBatch.Site.READY;
            };
        }

        @Override
        public boolean createIfAbsent(UUID citizen, UUID settlement, Rest rest) {
            assertEquals(SETTLEMENT, settlement);
            assertEquals(citizen.getLeastSignificantBits(), rest.point().x());
            attempts++;
            createdRest = rest;
            return rest.point().x() != 6 && nativeIds.add(citizen);
        }
    }

    private static CitizenProjectionBatch.Report run(List<CitizenPosition.State> rows, int start, Host host) {
        return CitizenProjectionBatch.reconcile(rows, SETTLEMENT, start, host).ok().toOptional().orElseThrow();
    }

    @Test
    void fractionalRestRequiresMatchingSupportAndRecreatesAtTheExactHeight() {
        var flat = row(1);
        var fractional = new CitizenPosition.State(flat.identity(), flat.position(), none(), none(), none(), 512);
        var host = new Host();
        assertEquals(1, run(List.of(fractional), 0, host).blocked());
        assertEquals(0, host.attempts);
        host.measuredOffset = 512;
        assertEquals(1, run(List.of(fractional), 0, host).created());
        assertEquals(fractional.rest().toOptional().orElseThrow(), host.createdRest);
        assertEquals(64.5, host.createdRest.feet().y());
        assertEquals(1, run(List.of(fractional), 0, host).present());
        assertEquals(1, host.attempts);
    }

    @Test
    void boundedContinuationDefersUncertainIdentityAndNeverReplacesConflicts() {
        var host = new Host();
        var rows = List.of(row(1), row(2), row(3), row(4), row(5), row(6), row(7));
        assertEquals(new CitizenProjectionBatch.Report(3, 1, 0, 1, 1, 0, 0, 0), run(rows, 0, host));
        assertEquals(3, host.queries.size());
        assertEquals(1, host.siteChecks);
        assertEquals(1, host.attempts);
        assertEquals(new CitizenProjectionBatch.Report(6, 0, 0, 1, 0, 1, 1, 0), run(rows, 3, host));
        assertEquals(4, host.siteChecks);
        assertEquals(2, host.attempts);
        assertEquals(new CitizenProjectionBatch.Report(7, 1, 0, 0, 0, 0, 0, 0), run(rows, 6, host));
        assertEquals(Set.of(new UUID(0, 1), new UUID(0, 7)), host.nativeIds);
        assertEquals(new CitizenProjectionBatch.Report(7, 0, 0, 0, 0, 0, 0, 0), run(rows, 7, host));
        assertEquals(new CitizenProjectionBatch.Report(3, 0, 1, 1, 1, 0, 0, 0), run(rows, 0, host));
        assertEquals(new CitizenProjectionBatch.Report(7, 0, 1, 0, 0, 0, 0, 0), run(rows, 6, host));
        assertEquals(3, host.attempts);
    }

    @Test
    void skipsForeignAndUnplacedRowsWithoutNativeAccess() {
        var host = new Host();
        var rows = List.of(
                new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, 1), FOREIGN),
                        some(new BlockPoint(1, 64, 0))),
                new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, 2), SETTLEMENT), none()),
                row(7));
        assertEquals(new CitizenProjectionBatch.Report(3, 1, 0, 0, 0, 0, 0, 2), run(rows, 0, host));
        assertEquals(List.of(new UUID(0, 7)), host.queries);
        assertEquals(1, host.siteChecks);
    }

    @Test
    void refusesInvalidCursorAndOversizedSnapshotBeforeHostAccess() {
        var host = new Host();
        var rows = List.of(row(1));
        for (int start : new int[] {-1, 2, Integer.MAX_VALUE}) {
            assertTrue(CitizenProjectionBatch.reconcile(rows, SETTLEMENT, start, host)
                    .isErrAnd(CitizenProjectionBatch.Failure.INVALID_CURSOR::equals));
        }
        var oversized = Collections.nCopies(CitizenProjectionBatch.MAX_SNAPSHOT_ROWS + 1, row(1));
        assertTrue(CitizenProjectionBatch.reconcile(oversized, SETTLEMENT, 0, host)
                .isErrAnd(CitizenProjectionBatch.Failure.CAPACITY::equals));
        assertEquals(new CitizenProjectionBatch.Report(0, 0, 0, 0, 0, 0, 0, 0), run(List.of(), 0, host));
        assertTrue(host.queries.isEmpty());
        assertEquals(0, host.attempts);
    }

    @Test
    void rejectsMissingContracts() {
        var host = new Host();
        var rows = List.of(row(1));
        assertThrows(NullPointerException.class, () -> CitizenProjectionBatch.reconcile(null, SETTLEMENT, 0, host));
        assertThrows(NullPointerException.class, () -> CitizenProjectionBatch.reconcile(rows, null, 0, host));
        assertThrows(NullPointerException.class, () -> CitizenProjectionBatch.reconcile(rows, SETTLEMENT, 0, null));
    }

    @Test
    void projectionContinuationSupportsSettlementsLargerThanOneStore() {
        var rows = new ArrayList<CitizenPosition.State>();
        for (int i = 1; i <= CitizenPopulation.MAX_ADMISSION_ROWS + 8; i++) rows.add(row(i));
        var host = new Host();
        int start = CitizenPopulation.MAX_ADMISSION_ROWS;
        assertEquals(new CitizenProjectionBatch.Report(start + 3, 3, 0, 0, 0, 0, 0, 0),
                run(rows, start, host));
        assertEquals(3, host.queries.size());
        assertEquals(3, host.attempts);
    }
}
