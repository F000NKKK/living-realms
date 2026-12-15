package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenBedReservationsTest {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static BlockPoint p(int x, int z) { return new BlockPoint(x, 64, z); }

    @Test void exactBedsAndStancesCannotBeSharedEvenWithReversedHalves() {
        var reservations = new CitizenBedReservations(2);
        var first = new CitizenBedReservations.Bed(WORLD, p(0, 0), p(1, 0));
        var second = new CitizenBedReservations.Bed(WORLD, p(0, 2), p(1, 2));
        assertFalse(reservations.reserve(A, first, p(0, 0)));
        assertTrue(reservations.reserve(A, first, p(0, 1)));
        assertFalse(reservations.reserve(B, first, p(1, 1)));
        assertFalse(reservations.reserve(B, new CitizenBedReservations.Bed(WORLD, p(1, 0), p(0, 0)), p(1, -1)));
        assertFalse(reservations.reserve(B, second, p(0, 1)));
        assertTrue(reservations.reserve(B, second, p(1, 1)));
        assertFalse(reservations.available(C, new CitizenBedReservations.Bed(OTHER, p(0, 0), p(1, 0))));
        assertEquals(A, reservations.next().orElseThrow().resident());
        assertEquals(B, reservations.next().orElseThrow().resident());
        reservations.release(A);
        assertTrue(reservations.reserve(C, first, p(0, 1)));
        reservations.clear();
        assertTrue(reservations.next().isEmpty());
    }

    @Test void repeatedReservationKeepsOriginalIdentityAndCannotMoveSleepingResident() {
        var reservations = new CitizenBedReservations(2);
        var first = new CitizenBedReservations.Bed(WORLD, p(0, 0), p(1, 0));
        var second = new CitizenBedReservations.Bed(WORLD, p(0, 2), p(1, 2));
        assertTrue(reservations.reserve(A, first, p(0, 1)));
        var original = reservations.get(A).orElseThrow();
        assertTrue(reservations.reserve(A, first, p(0, 1)));
        assertSame(original, reservations.get(A).orElseThrow());
        assertFalse(reservations.reserve(A, first, p(1, 1)));
        assertFalse(reservations.reserve(A, second, p(1, 1)));
        reservations.release(A);
        assertTrue(reservations.reserve(A, second, p(1, 1)));
        assertNotSame(original, reservations.get(A).orElseThrow());
    }

    @Test void dimensionsHaveIndependentBedAndStanceClaims() {
        var reservations = new CitizenBedReservations(2);
        assertTrue(reservations.reserve(A, new CitizenBedReservations.Bed(WORLD, p(0, 0), p(1, 0)), p(0, 1)));
        assertTrue(reservations.reserve(B, new CitizenBedReservations.Bed(OTHER, p(0, 0), p(1, 0)), p(0, 1)));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBedReservations.Bed(WORLD, p(0, 0), p(2, 0)));
    }
}
