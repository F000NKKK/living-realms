package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MemoryScopeTest {

    private static final int LENGTH = 64;
    private static final long BYTES = (long) LENGTH * Integer.BYTES;
    private static final int TIMEOUT_SECONDS = 5;

    private static IntColumn allocate(MemoryScope scope) {
        return scope.allocateIntArray(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void nestedScopesReleaseNativeResourcesAndReturnBudget() {
        var budget = new MemoryBudget(BYTES * 2);
        var parent = new MemoryScope(budget);
        var outer = allocate(parent);
        var child = parent.child();
        var inner = allocate(child);
        assertEquals(MemoryScopeState.OPEN, parent.state());
        assertEquals(LENGTH, outer.length());
        assertEquals(BYTES, outer.byteSize());
        outer.set(0, 42);
        assertEquals(42, outer.get(0));
        assertFalse(outer instanceof AutoCloseable);
        assertEquals(BYTES * 2, budget.reservedBytes());
        assertEquals(err(new MemoryBudgetExceeded(BYTES, 0)), parent.allocateIntArray(LENGTH));
        child.close();
        assertEquals(MemoryScopeState.CLOSED, child.state());
        assertEquals(BYTES, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> inner.get(0));
        assertEquals(42, outer.get(0));
        parent.close();
        parent.close();
        assertEquals(MemoryScopeState.CLOSED, parent.state());
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> outer.set(0, 0));
        assertThrows(IllegalStateException.class, parent::child);
        assertThrows(IllegalStateException.class, () -> parent.allocateIntArray(LENGTH));
        assertThrows(IllegalStateException.class, () -> parent.own(() -> { }));
    }

    @Test
    void closesResourcesInReverseOrderAndRejectsDuplicateOwnership() {
        var order = new ArrayList<Integer>();
        try (var parent = new MemoryScope(new MemoryBudget(0))) {
            AutoCloseable first = () -> order.add(1);
            assertSame(first, parent.own(first));
            assertThrows(IllegalArgumentException.class, () -> parent.own(first));
            assertThrows(IllegalArgumentException.class, () -> parent.own(parent));
            var child = parent.child();
            child.own(() -> order.add(2));
            parent.own(() -> {
                assertEquals(MemoryScopeState.CLOSING, parent.state());
                assertThrows(IllegalStateException.class, parent::close);
                order.add(3);
            });
        }
        assertEquals(List.of(3, 2, 1), order);
    }

    @Test
    void allocationFailuresRollBackAccounting() {
        var budget = new MemoryBudget(BYTES);
        try (var scope = new MemoryScope(budget)) {
            assertEquals(err(new InvalidMemorySize(0)), scope.allocateIntArray(0));
            assertEquals(err(new InvalidMemorySize(-Integer.BYTES)), scope.allocateIntArray(-1));
            var failure = new IllegalStateException();
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> scope.allocateIntArray(LENGTH, count -> { throw failure; })));
            assertEquals(0, budget.reservedBytes());
            assertThrows(NullPointerException.class, () -> scope.allocateIntArray(LENGTH, count -> null));
            assertEquals(0, budget.reservedBytes());
            assertThrows(NullPointerException.class, () -> scope.allocateIntArray(LENGTH, null));
            assertThrows(NullPointerException.class, () -> scope.own(null));
            allocate(scope);
        }
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> new MemoryScope(null));
    }

    @Test
    void failedRegistrationClosesUnpublishedNativeResource() {
        var budget = new MemoryBudget(BYTES);
        var scope = new MemoryScope(budget);
        var array = new NativeIntArray(LENGTH);
        assertThrows(IllegalStateException.class, () -> scope.allocateIntArray(LENGTH, count -> {
            scope.close();
            return array;
        }));
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> array.get(0));
    }

    @Test
    void failedPhysicalCleanupDoesNotPretendReservationWasReleased() {
        var budget = new MemoryBudget(BYTES);
        var scope = new MemoryScope(budget);
        var array = new NativeIntArray(LENGTH);
        array.close();
        var failure = assertThrows(IllegalStateException.class, () -> scope.allocateIntArray(LENGTH, count -> {
            scope.close();
            return array;
        }));
        assertEquals(1, failure.getSuppressed().length);
        assertEquals(BYTES, budget.reservedBytes());
    }

    @Test
    void cleanupFailureDoesNotSkipIndependentResources() {
        var budget = new MemoryBudget(BYTES);
        var scope = new MemoryScope(budget);
        var column = allocate(scope);
        var first = new IllegalStateException();
        var second = new java.io.IOException();
        scope.own(() -> { throw first; });
        scope.own(() -> { throw second; });
        var error = assertThrows(MemoryScopeCloseException.class, scope::close);
        assertEquals(List.of(second, first), List.of(error.getSuppressed()));
        assertEquals(MemoryScopeState.FAILED, scope.state());
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> column.get(0));
        assertThrows(IllegalStateException.class, scope::close);
    }

    @Test
    void fatalCleanupFailureIsNotSwallowed() {
        var scope = new MemoryScope(new MemoryBudget(0));
        var defect = new AssertionError();
        scope.own(() -> { throw defect; });
        assertSame(defect, assertThrows(AssertionError.class, scope::close));
        assertEquals(MemoryScopeState.FAILED, scope.state());
    }

    @Test
    void foreignThreadCannotChangeOrCloseScope() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var pool = Executors.newSingleThreadExecutor();
            try {
                var operations = List.<Runnable>of(scope::close, scope::state, scope::child,
                        () -> scope.allocateIntArray(LENGTH), () -> scope.own(() -> { }));
                for (var operation : operations) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
                }
                assertEquals(MemoryScopeState.OPEN, scope.state());
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        }
    }
}
