package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ScopedWorkQuotaTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static ScopedWorkQuota.Scope scope(int k, int s) { return new ScopedWorkQuota.Scope(id(k), id(s)); }

    @Test
    void independentScopesShareOnlyAncestorCeilings() {
        var quota = new ScopedWorkQuota(new ScopedWorkQuota.Limits(4, 2, 1, 1));
        var a = quota.acquire(scope(1, 11)).orElseThrow();
        assertTrue(quota.acquire(scope(1, 11)).isEmpty());
        var b = quota.acquire(scope(1, 12)).orElseThrow();
        assertTrue(quota.acquire(scope(1, 13)).isEmpty());
        var c = quota.acquire(scope(2, 21)).orElseThrow();
        var d = quota.acquire(scope(2, 22)).orElseThrow();
        assertTrue(quota.acquire(scope(3, 31)).isEmpty());
        assertEquals(4, quota.worldUsed());
        assertEquals(2, quota.kingdomUsed(id(1)));
        assertEquals(1, quota.settlementUsed(id(11)));
        assertEquals(0, quota.residentUsed(id(90)));
        assertTrue(a.bindResident(id(90)));
        assertFalse(a.bindResident(id(91)));
        assertFalse(b.bindResident(id(90)));
        assertTrue(b.bindResident(id(91)));
        assertEquals(1, quota.residentUsed(id(90)));
        assertTrue(a.unbindResident());
        assertFalse(a.unbindResident());
        assertTrue(c.bindResident(id(90)));
        a.close(); a.close();
        assertFalse(a.bindResident(id(92)));
        assertEquals(0, quota.settlementUsed(id(11)));
        assertEquals(1, quota.kingdomUsed(id(1)));
        assertEquals(3, quota.worldUsed());
        var e = quota.acquire(scope(3, 31)).orElseThrow();
        b.close(); c.close(); d.close(); e.close();
        assertEquals(0, quota.worldUsed());
        assertEquals(0, quota.kingdomUsed(id(1)));
        assertEquals(0, quota.residentUsed(id(90)));
    }

    @Test
    void limitsAreValidatedAndResidentsCanHoldMultipleClaims() {
        assertThrows(IllegalArgumentException.class, () -> new ScopedWorkQuota.Limits(0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ScopedWorkQuota.Limits(1, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ScopedWorkQuota.Limits(1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ScopedWorkQuota.Limits(1, 1, 1, 0));
        var quota = new ScopedWorkQuota(new ScopedWorkQuota.Limits(8, 8, 8, 2));
        var a = quota.acquire(scope(1, 11)).orElseThrow();
        var b = quota.acquire(scope(1, 11)).orElseThrow();
        var c = quota.acquire(scope(1, 11)).orElseThrow();
        assertTrue(a.bindResident(id(9)));
        assertTrue(b.bindResident(id(9)));
        assertFalse(c.bindResident(id(9)));
        a.close();
        assertEquals(1, quota.residentUsed(id(9)));
        assertTrue(c.bindResident(id(9)));
        b.close(); c.close();
    }

    @Test
    void simultaneousAdmissionsAndIndependentWorldInstances() throws Exception {
        var limits = new ScopedWorkQuota.Limits(4, 4, 4, 1);
        var first = new ScopedWorkQuota(limits);
        var second = new ScopedWorkQuota(limits);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var start = new CountDownLatch(1);
            var results = new java.util.ArrayList<java.util.concurrent.Future<java.util.Optional<ScopedWorkQuota.Lease>>>();
            for (int i = 0; i < 8; i++) {
                int n = i;
                results.add(pool.submit(() -> { start.await(); return first.acquire(scope(n + 1, n + 100)); }));
            }
            start.countDown();
            var leases = new java.util.ArrayList<ScopedWorkQuota.Lease>();
            for (var result : results) result.get().ifPresent(leases::add);
            assertEquals(4, leases.size());
            assertEquals(4, first.worldUsed());
            try (var independent = second.acquire(scope(1, 100)).orElseThrow()) {
                assertEquals(1, second.worldUsed());
            }
            leases.forEach(ScopedWorkQuota.Lease::close);
        }
        assertEquals(0, first.worldUsed());
        assertEquals(0, second.worldUsed());
    }
}
