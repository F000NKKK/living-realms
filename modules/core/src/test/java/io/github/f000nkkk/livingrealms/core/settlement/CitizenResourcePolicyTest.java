package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy.*;

class CitizenResourcePolicyTest {
    @Test
    void unknownSupplyNeverAuthorizesBirth() {
        var supply = new Supply(false, Long.MAX_VALUE, Integer.MAX_VALUE, 4, 1);
        assertEquals(Decision.UNKNOWN, conception(supply));
        assertEquals(Decision.UNKNOWN, delivery(supply));
    }

    @Test
    void reservationsConsumeHousingBeforeConception() {
        var supply = new Supply(true, 105, 5, 4, 1);
        assertEquals(Decision.NO_HOUSING, conception(supply));
        assertEquals(Decision.AVAILABLE, delivery(supply));
        assertEquals(Decision.NO_HOUSING, delivery(new Supply(true, 105, 4, 4, 1)));
    }

    @Test
    void exactFoodBoundaryIsInclusive() {
        assertEquals(Decision.NO_FOOD, conception(new Supply(true, 104, 5, 4, 0)));
        assertEquals(Decision.AVAILABLE, conception(new Supply(true, 105, 5, 4, 0)));
        assertEquals(Decision.AVAILABLE, conception(new Supply(true, 106, 5, 4, 0)));
        assertEquals(Decision.NO_FOOD, delivery(new Supply(true, 104, 5, 4, 1)));
        assertEquals(Decision.AVAILABLE, delivery(new Supply(true, 105, 5, 4, 1)));
    }

    @Test
    void rejectsNegativeObservationsAndAvoidsIntegerOverflow() {
        assertThrows(IllegalArgumentException.class, () -> new Supply(true, -1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Supply(true, 0, -1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Supply(true, 0, 0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Supply(true, 0, 0, 0, -1));
        assertEquals(Decision.NO_HOUSING, conception(new Supply(true, Long.MAX_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE, 1)));
        assertEquals(Decision.NO_FOOD, delivery(new Supply(true, Integer.MAX_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE, 0)));
    }
}
