package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenMealVisitsTest {
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static UUID id(int n) { return new UUID(0, n); }
    private static BlockPoint berth(int x) { return new BlockPoint(x, 64, 0); }

    @Test
    void boundedVisitsReserveIdentityAndDimensionBerthUntilExactRelease() {
        var visits = new CitizenMealVisits<Object>();
        var first = new Object();
        var second = new Object();
        var third = new Object();
        var fourth = new Object();
        assertFalse(visits.full());
        assertFalse(visits.busy(id(1)));
        assertTrue(visits.admit(id(1), WORLD, berth(1), first));
        assertTrue(visits.busy(id(1)));
        assertFalse(visits.admit(id(1), WORLD, berth(2), second));
        assertTrue(visits.reserved(WORLD, id(2), berth(1)));
        assertFalse(visits.reserved(WORLD, id(1), berth(1)));
        assertFalse(visits.reserved(OTHER, id(2), berth(1)));
        assertFalse(visits.reserved(WORLD, id(2), berth(2)));
        assertFalse(visits.admit(id(2), WORLD, berth(1), second));
        assertTrue(visits.admit(id(2), OTHER, berth(1), second));
        assertTrue(visits.admit(id(3), WORLD, berth(3), third));
        assertTrue(visits.admit(id(4), WORLD, berth(4), fourth));
        assertEquals(4, CitizenMealVisits.CAPACITY);
        assertTrue(visits.full());
        assertFalse(visits.admit(id(5), WORLD, berth(5), new Object()));
        var snapshot = visits.snapshot();
        assertEquals(List.of(first, second, third, fourth), snapshot);
        assertThrows(UnsupportedOperationException.class, () -> snapshot.clear());
        assertFalse(visits.remove(id(5), first));
        assertFalse(visits.remove(id(1), second));
        assertTrue(visits.remove(id(1), first));
        assertFalse(visits.remove(id(1), first));
        assertFalse(visits.reserved(WORLD, id(5), berth(1)));
        assertTrue(visits.admit(id(5), WORLD, berth(1), first));
        assertEquals(List.of(first, second, third, fourth), snapshot);
        var released = new ArrayList<Object>();
        visits.clear(released::add);
        assertEquals(List.of(second, third, fourth, first), released);
        visits.clear(released::add);
        assertEquals(4, released.size());
        assertTrue(visits.snapshot().isEmpty());
    }

    @Test
    void failedCleanupStillReleasesEachIndependentMealVisit() {
        var visits = new CitizenMealVisits<Integer>();
        for (int i = 1; i <= 4; i++) {
            assertTrue(visits.admit(id(i), WORLD, berth(i), i));
        }
        var firstFailure = new IllegalStateException("first cleanup failed");
        var laterFailure = new IllegalArgumentException("third cleanup failed");
        var released = new ArrayList<Integer>();

        var failure = assertThrows(IllegalStateException.class, () -> visits.clear(job -> {
            released.add(job);
            if (job == 1 || job == 2) throw firstFailure;
            if (job == 3) throw laterFailure;
        }));
        assertSame(firstFailure, failure);
        assertArrayEquals(new Throwable[]{laterFailure}, failure.getSuppressed());
        assertEquals(List.of(1, 2, 3, 4), released);
        assertTrue(visits.snapshot().isEmpty());
        assertTrue(visits.admit(id(5), WORLD, berth(1), 5));
    }

    @Test
    void nullCleanupDoesNotLoseAnExistingReservation() {
        var visits = new CitizenMealVisits<Integer>();
        assertTrue(visits.admit(id(1), WORLD, berth(1), 1));
        assertThrows(NullPointerException.class, () -> visits.clear(null));
        assertEquals(List.of(1), visits.snapshot());
        assertTrue(visits.reserved(WORLD, id(2), berth(1)));
    }

    @Test
    void invalidAdmissionDoesNotAcquireCapacity() {
        var visits = new CitizenMealVisits<Object>();
        var job = new Object();
        assertThrows(NullPointerException.class, () -> visits.admit(null, WORLD, berth(1), job));
        assertThrows(NullPointerException.class, () -> visits.admit(id(1), null, berth(1), job));
        assertThrows(NullPointerException.class, () -> visits.admit(id(1), WORLD, null, job));
        assertThrows(NullPointerException.class, () -> visits.admit(id(1), WORLD, berth(1), null));
        assertTrue(visits.snapshot().isEmpty());
    }
}
