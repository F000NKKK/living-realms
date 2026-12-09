package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class StoragePlacementAdmissionTest {

    private static final UUID SETTLEMENT = new UUID(0, 1);
    private static final UUID FOREIGN = new UUID(0, 2);

    @Test
    void eligibleNewMemberPlacementEnrollsWithoutManualZone() {
        assertEquals(SETTLEMENT, StoragePlacementAdmission.decide(true, some(SETTLEMENT),
                some(SETTLEMENT), true, false).ok().toOptional().orElseThrow());
        assertEquals(FOREIGN, StoragePlacementAdmission.decide(true, some(FOREIGN),
                some(FOREIGN), true, false).ok().toOptional().orElseThrow());
    }

    @Test
    void rejectsDiscoveryOutsideTerritoryForeignAndUnaffiliatedPlacements() {
        assertTrue(StoragePlacementAdmission.decide(false, some(SETTLEMENT), some(SETTLEMENT), true, false)
                .isErrAnd(StoragePlacementAdmission.Failure.NOT_NEW_PLACEMENT::equals));
        assertTrue(StoragePlacementAdmission.decide(true, none(), some(SETTLEMENT), true, false)
                .isErrAnd(StoragePlacementAdmission.Failure.NO_TERRITORY::equals));
        assertTrue(StoragePlacementAdmission.decide(true, some(SETTLEMENT), none(), true, false)
                .isErrAnd(StoragePlacementAdmission.Failure.NOT_MEMBER::equals));
        assertTrue(StoragePlacementAdmission.decide(true, some(SETTLEMENT), some(FOREIGN), true, false)
                .isErrAnd(StoragePlacementAdmission.Failure.NOT_MEMBER::equals));
    }

    @Test
    void protectionAndPrivateOptOutOverrideMatchingMembership() {
        assertTrue(StoragePlacementAdmission.decide(true, some(SETTLEMENT), some(SETTLEMENT), false, false)
                .isErrAnd(StoragePlacementAdmission.Failure.PROTECTED::equals));
        assertTrue(StoragePlacementAdmission.decide(true, some(SETTLEMENT), some(SETTLEMENT), true, true)
                .isErrAnd(StoragePlacementAdmission.Failure.PRIVATE::equals));
        assertThrows(NullPointerException.class,
                () -> StoragePlacementAdmission.decide(true, null, some(SETTLEMENT), true, false));
        assertThrows(NullPointerException.class,
                () -> StoragePlacementAdmission.decide(true, some(SETTLEMENT), null, true, false));
    }
}
