package io.github.f000nkkk.livingrealms.foundation.memory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class TypedSlabTest {

    private static final int CAPACITY = 3;
    private static final int WIDTH = 40;
    private static final int BYTES = CAPACITY * (9 + WIDTH);

    @Test
    void unalignedFieldsPreserveNativeOrderAndBits() {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var slab = GenerationalSlab.allocate(arena, CAPACITY, WIDTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                long first = slab.tryAcquire();
                long handle = slab.tryAcquire();
                var expected = ByteBuffer.allocate(WIDTH).order(ByteOrder.nativeOrder());
                slab.setShort(handle, 1, (short) 0x8123);
                expected.putShort(1, (short) 0x8123);
                slab.setInt(handle, 3, 0x89abcdef);
                expected.putInt(3, 0x89abcdef);
                slab.setLong(handle, 7, 0x0123456789abcdefL);
                expected.putLong(7, 0x0123456789abcdefL);
                slab.setFloat(handle, 15, -3.25f);
                expected.putFloat(15, -3.25f);
                slab.setDouble(handle, 19, -0.125);
                expected.putDouble(19, -0.125);
                assertEquals((short) 0x8123, slab.getShort(handle, 1));
                assertEquals(0x89abcdef, slab.getInt(handle, 3));
                assertEquals(0x0123456789abcdefL, slab.getLong(handle, 7));
                assertEquals(-3.25f, slab.getFloat(handle, 15));
                assertEquals(-0.125, slab.getDouble(handle, 19));
                for (int i = 0; i < WIDTH; i++) {
                    assertEquals(expected.get(i), slab.getByte(handle, i));
                    assertEquals((byte) 0, slab.getByte(first, i));
                }
                assertThrows(IndexOutOfBoundsException.class, () -> slab.setLong(handle, WIDTH - 7, 1));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.getDouble(handle, WIDTH - 7));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.setInt(handle, -1, 1));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.getShort(handle, WIDTH - 1));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.setFloat(handle, WIDTH - 3, 1));
                for (int i = 0; i < WIDTH; i++) {
                    assertEquals(expected.get(i), slab.getByte(handle, i));
                }
                assertTrue(slab.release(handle));
                assertThrows(IllegalArgumentException.class, () -> slab.getInt(handle, 3));
                assertThrows(IllegalArgumentException.class, () -> slab.setDouble(handle, 19, 1));
            }
        }
    }

    @Test
    void fillAndCopySupportOverlapAndValidateBothRanges() {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var slab = GenerationalSlab.allocate(arena, CAPACITY, WIDTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                long a = slab.tryAcquire();
                long b = slab.tryAcquire();
                for (int i = 0; i < WIDTH; i++) {
                    slab.setByte(a, i, (byte) i);
                }
                slab.fill(b, 0, WIDTH, (byte) 99);
                slab.copy(a, 2, b, 5, 10);
                for (int i = 0; i < WIDTH; i++) {
                    assertEquals((byte) (i >= 5 && i < 15 ? i - 3 : 99), slab.getByte(b, i));
                }
                slab.copy(a, 0, a, 3, 12);
                for (int i = 0; i < 12; i++) {
                    assertEquals((byte) i, slab.getByte(a, i + 3));
                }
                slab.copy(a, 3, a, 0, 12);
                for (int i = 0; i < 12; i++) {
                    assertEquals((byte) i, slab.getByte(a, i));
                }
                slab.fill(a, WIDTH, 0, (byte) 0);
                slab.copy(a, WIDTH, b, WIDTH, 0);
                assertThrows(IndexOutOfBoundsException.class, () -> slab.fill(b, WIDTH - 1, 2, (byte) 0));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.fill(b, 0, -1, (byte) 0));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.copy(a, 0, b, WIDTH - 1, 2));
                assertThrows(IndexOutOfBoundsException.class, () -> slab.copy(a, WIDTH - 1, b, 0, 2));
                assertTrue(slab.release(a));
                assertThrows(IllegalArgumentException.class, () -> slab.copy(a, 0, b, 0, 1));
                assertThrows(IllegalArgumentException.class, () -> slab.copy(b, 0, a, 0, 1));
                assertThrows(IllegalArgumentException.class, () -> slab.fill(a, 0, 1, (byte) 0));
                for (int i = 0; i < WIDTH; i++) {
                    assertEquals((byte) (i >= 5 && i < 15 ? i - 3 : 99), slab.getByte(b, i));
                }
                long reused = slab.tryAcquire();
                for (int i = 0; i < WIDTH; i++) {
                    assertEquals((byte) 0, slab.getByte(reused, i));
                }
            }
        }
    }
}
