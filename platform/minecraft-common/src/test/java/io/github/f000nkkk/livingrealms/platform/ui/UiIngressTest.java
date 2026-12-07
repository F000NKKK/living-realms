package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.HashSet;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiIngressTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);

    private static UiIngress open(int capacity, MemoryBudget budget) {
        return UiIngress.create(capacity, budget).ok().toOptional().orElseThrow();
    }

    @Test
    void limitsAttemptsPerPlayerAndGloballyUntilNextTick() {
        var budget = new MemoryBudget(4096);
        try (var ingress = open(2, budget)) {
            ingress.nextTick();
            assertTrue(ingress.admit(FIRST));
            assertFalse(ingress.admit(FIRST));
            assertTrue(ingress.admit(SECOND));
            assertFalse(ingress.admit(THIRD));
            assertFalse(ingress.admit(FIRST));
            ingress.nextTick();
            assertTrue(ingress.admit(THIRD));
            assertTrue(ingress.admit(FIRST));
            assertFalse(ingress.admit(SECOND));
            ingress.nextTick();
            assertTrue(ingress.admit(SECOND));
            assertTrue(budget.reservedBytes() > 0);
            assertEquals(1, budget.snapshot().activeReservations());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void comparesFullUuidEvenWithIdenticalHashKeys() {
        try (var ingress = open(4, new MemoryBudget(4096))) {
            var a = new UUID(0, 0);
            var b = new UUID(1, 1L << 32);
            var c = new UUID(2, 2L << 32);
            assertTrue(ingress.admit(a));
            assertTrue(ingress.admit(b));
            assertTrue(ingress.admit(c));
            assertFalse(ingress.admit(a));
            assertFalse(ingress.admit(b));
            assertFalse(ingress.admit(c));
            assertTrue(ingress.admit(new UUID(Long.MIN_VALUE, Long.MAX_VALUE)));
            ingress.nextTick();
            assertTrue(ingress.admit(b));
            assertTrue(ingress.admit(a));
        }
    }

    @Test
    void matchesReferenceSetAcrossRepeatedTicks() {
        var random = new Random(0x4c52L);
        var pool = new UUID[64];
        for (int i = 0; i < pool.length; i++) {
            pool[i] = new UUID(random.nextLong(), random.nextLong());
        }
        var budget = new MemoryBudget(4096);
        try (var ingress = open(16, budget)) {
            long reserved = budget.reservedBytes();
            for (int tick = 0; tick < 200; tick++) {
                var expected = new HashSet<UUID>();
                for (int request = 0; request < 128; request++) {
                    var player = pool[random.nextInt(pool.length)];
                    assertEquals(expected.size() < 16 && expected.add(player), ingress.admit(player));
                }
                ingress.nextTick();
                assertEquals(reserved, budget.reservedBytes());
            }
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void validatesLimitsArgumentsAndOwnerThread() throws InterruptedException {
        var budget = new MemoryBudget(4096);
        assertTrue(UiIngress.create(0, budget).isErrAnd(e -> e == UiError.INGRESS_CAPACITY));
        assertTrue(UiIngress.create(-1, budget).isErrAnd(e -> e == UiError.INGRESS_CAPACITY));
        assertTrue(UiIngress.create(UiIngress.MAX_CAPACITY + 1, budget).isErrAnd(e -> e == UiError.INGRESS_CAPACITY));
        assertTrue(UiIngress.create(UiIngress.MAX_CAPACITY, budget).isErrAnd(e -> e == UiError.INGRESS_MEMORY));
        assertThrows(NullPointerException.class, () -> UiIngress.create(1, null));
        var emptyBudget = new MemoryBudget(0);
        assertTrue(UiIngress.create(1, emptyBudget).isErrAnd(e -> e == UiError.INGRESS_MEMORY));
        assertEquals(0, emptyBudget.reservedBytes());
        var ingress = open(1, budget);
        assertThrows(NullPointerException.class, () -> ingress.admit(null));
        assertWrongThread(() -> ingress.admit(FIRST));
        assertWrongThread(ingress::nextTick);
        assertWrongThread(ingress::close);
        assertTrue(ingress.admit(FIRST));
        ingress.close();
        ingress.close();
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> ingress.admit(FIRST));
        assertThrows(IllegalStateException.class, ingress::nextTick);
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var error = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }
}
