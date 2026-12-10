package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class CitizenArrivalFacingTest {
    private static final UUID SETTLEMENT = new UUID(1, 0);
    private static final UUID CITIZEN = new UUID(2, 0);
    private static final BlockPoint FIRST = new BlockPoint(3, 64, 5);
    private static final BlockPoint SECOND = new BlockPoint(4, 64, 5);

    @Test
    void projectsOnlyTheMostRecentCommittedFacingForTheExactCitizenAndCell() {
        var headings = new CitizenArrivalFacing();
        assertEquals(0.0F, headings.yawAt(CITIZEN, SETTLEMENT, FIRST));
        headings.remember(CITIZEN, SETTLEMENT, FIRST, -90.0F);
        assertEquals(-90.0F, headings.yawAt(CITIZEN, SETTLEMENT, FIRST));
        assertEquals(0.0F, headings.yawAt(CITIZEN, new UUID(1, 1), FIRST));
        assertEquals(0.0F, headings.yawAt(new UUID(2, 1), SETTLEMENT, FIRST));
        assertEquals(0.0F, headings.yawAt(CITIZEN, SETTLEMENT, SECOND));
        headings.remember(CITIZEN, SETTLEMENT, SECOND, 180.0F);
        headings.remember(CITIZEN, SETTLEMENT, SECOND, Float.NaN);
        assertEquals(180.0F, headings.yawAt(CITIZEN, SETTLEMENT, SECOND));
        assertEquals(0.0F, headings.yawAt(CITIZEN, SETTLEMENT, FIRST));
    }

    @Test
    void boundsWorldSessionMemoryByRecencyAndClearsItOnShutdown() {
        var headings = new CitizenArrivalFacing();
        for (int i = 0; i < 128; i++) {
            headings.remember(new UUID(2, i), SETTLEMENT, FIRST, 90.0F);
        }
        headings.remember(CITIZEN, SETTLEMENT, FIRST, 180.0F);
        headings.remember(new UUID(2, 128), SETTLEMENT, FIRST, -90.0F);
        assertEquals(0.0F, headings.yawAt(new UUID(2, 1), SETTLEMENT, FIRST));
        assertEquals(180.0F, headings.yawAt(CITIZEN, SETTLEMENT, FIRST));
        assertEquals(-90.0F, headings.yawAt(new UUID(2, 128), SETTLEMENT, FIRST));
        headings.clear();
        assertEquals(0.0F, headings.yawAt(CITIZEN, SETTLEMENT, FIRST));
    }
}
