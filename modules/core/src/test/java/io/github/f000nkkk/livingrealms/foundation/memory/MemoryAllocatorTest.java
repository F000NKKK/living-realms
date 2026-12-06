package io.github.f000nkkk.livingrealms.foundation.memory;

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

final class MemoryAllocatorTest {

    private static final int LENGTH = 64;
    private static final long BYTES = (long) LENGTH * Integer.BYTES;
    private static final int TIMEOUT_SECONDS = 5;

    private static IntColumn allocate(MemoryScope scope) {
        return scope.allocateIntArray(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void bothBackendsShareBudgetLifetimeAndBounds() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            assertSame(backend, scope.backend());
            var child = scope.child();
            assertSame(backend, child.backend());
            var column = allocate(child);
            assertFalse(column instanceof AutoCloseable);
            assertEquals(LENGTH, column.length());
            assertEquals(BYTES, column.byteSize());
            assertEquals(BYTES, budget.reservedBytes());
            assertEquals(err(new MemoryBudgetExceeded(BYTES, 0)), scope.allocateIntArray(LENGTH));
            for (int i = 0; i < LENGTH; i++) {
                assertEquals(0, column.get(i));
                column.set(i, i);
            }
            for (int i = 0; i < LENGTH; i++) {
                assertEquals(i, column.get(i));
            }
            assertThrows(IndexOutOfBoundsException.class, () -> column.get(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> column.get(LENGTH));
            assertThrows(IndexOutOfBoundsException.class, () -> column.set(-1, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> column.set(LENGTH, 0));
            scope.close();
            assertEquals(MemoryScopeState.CLOSED, child.state());
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> column.get(0));
            assertThrows(IllegalStateException.class, () -> column.set(0, 0));
        }
    }

    @Test
    void defaultBackendRemainsNativeAndRejectsNullPolicy() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            assertSame(MemoryBackend.NATIVE, scope.backend());
        }
        assertThrows(NullPointerException.class, () -> new MemoryScope(new MemoryBudget(0), null));
        assertThrows(IllegalArgumentException.class, () -> new HeapIntArray(0));
        assertThrows(IllegalArgumentException.class, () -> new HeapIntArray(-1));
        try (var heap = MemoryAllocator.allocateInt(MemoryBackend.HEAP, LENGTH);
             var nativeColumn = MemoryAllocator.allocateInt(MemoryBackend.NATIVE, LENGTH)) {
            assertInstanceOf(HeapIntArray.class, heap);
            assertInstanceOf(NativeIntArray.class, nativeColumn);
        }
    }

    @Test
    void heapBackendReleasesReferencesAndRejectsForeignThread() throws Exception {
        var heap = new HeapIntArray(LENGTH);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var read = pool.submit(() -> heap.get(0));
            var write = pool.submit(() -> heap.set(0, 7));
            var close = pool.submit(heap::close);
            for (var future : java.util.List.of(read, write, close)) {
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
            }
            assertEquals(0, heap.get(0));
            heap.close();
            assertThrows(IllegalStateException.class, heap::close);
            assertThrows(IllegalStateException.class, () -> heap.get(0));
            assertThrows(IllegalStateException.class, () -> heap.set(0, 0));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }

    @Test
    void reservationRollsBackWhenSelectedBackendFails() {
        var budget = new MemoryBudget(BYTES);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var defect = new OutOfMemoryError("Injected allocation failure");
            assertSame(defect, assertThrows(OutOfMemoryError.class,
                    () -> scope.allocateIntArray(LENGTH, count -> { throw defect; })));
            assertEquals(0, budget.reservedBytes());
            assertEquals(MemoryScopeState.OPEN, scope.state());
            allocate(scope);
        }
        assertEquals(0, budget.reservedBytes());
    }
}
