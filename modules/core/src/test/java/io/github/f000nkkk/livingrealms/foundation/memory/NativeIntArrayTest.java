package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class NativeIntArrayTest {

    private static final int LENGTH = 64;
    private static final int TIMEOUT_SECONDS = 5;

    @Test
    void allocationFailureClosesArenaAndPreservesDefect() {
        var captured = new java.util.concurrent.atomic.AtomicReference<java.lang.foreign.Arena>();
        var failure = new IllegalStateException();
        var actual = assertThrows(IllegalStateException.class, () -> new NativeIntArray(LENGTH, (arena, count) -> {
            captured.set(arena);
            throw failure;
        }));
        org.junit.jupiter.api.Assertions.assertSame(failure, actual);
        org.junit.jupiter.api.Assertions.assertFalse(captured.get().scope().isAlive());
        assertThrows(NullPointerException.class, () -> new NativeIntArray(LENGTH, null));
    }

    @Test
    void nativeColumnStoresPrimitivesAndStartsZeroed() {
        try (var column = new NativeIntArray(LENGTH)) {
            assertEquals(LENGTH, column.length());
            assertEquals((long) LENGTH * Integer.BYTES, column.byteSize());
            for (int i = 0; i < LENGTH; i++) {
                assertEquals(0, column.get(i));
                column.set(i, i);
            }
            for (int i = 0; i < LENGTH; i++) {
                assertEquals(i, column.get(i));
            }
            column.set(0, Integer.MIN_VALUE);
            column.set(LENGTH - 1, Integer.MAX_VALUE);
            assertEquals(Integer.MIN_VALUE, column.get(0));
            assertEquals(Integer.MAX_VALUE, column.get(LENGTH - 1));
        }
    }

    @Test
    void rejectsInvalidLengthsAndIndices() {
        assertThrows(IllegalArgumentException.class, () -> new NativeIntArray(0));
        assertThrows(IllegalArgumentException.class, () -> new NativeIntArray(-1));
        try (var column = new NativeIntArray(LENGTH)) {
            assertThrows(IndexOutOfBoundsException.class, () -> column.get(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> column.get(LENGTH));
            assertThrows(IndexOutOfBoundsException.class, () -> column.set(-1, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> column.set(LENGTH, 0));
        }
    }

    @Test
    void closedMemoryCannotBeAccessed() {
        var column = new NativeIntArray(LENGTH);
        try (column) {
            column.set(0, 7);
        }
        assertThrows(IllegalStateException.class, () -> column.get(0));
        assertThrows(IllegalStateException.class, () -> column.set(0, 0));
        assertThrows(IllegalStateException.class, column::close);
    }

    @Test
    void confinedMemoryRejectsForeignThreadAccessAndClose() throws Exception {
        try (var column = new NativeIntArray(LENGTH)) {
            var pool = Executors.newSingleThreadExecutor();
            try {
                var read = pool.submit(() -> column.get(0));
                var write = pool.submit(() -> column.set(0, 1));
                var close = pool.submit(column::close);
                assertInstanceOf(WrongThreadException.class,
                        assertThrows(ExecutionException.class, () -> read.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
                assertInstanceOf(WrongThreadException.class,
                        assertThrows(ExecutionException.class, () -> write.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
                assertInstanceOf(WrongThreadException.class,
                        assertThrows(ExecutionException.class, () -> close.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
                assertEquals(0, column.get(0));
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
