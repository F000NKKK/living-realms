package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;
import java.util.Random;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class VectorFloatKernelsTest {

    private static final int BYTES_PER_ROW = 40;
    private static final long SEED = 20261206L;
    private static final float[] SPECIAL = {0.0f, -0.0f, Float.NaN, Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY, Float.MAX_VALUE, Float.MIN_VALUE, Float.MIN_NORMAL, -1.0f, 1.0f};

    private static GenerationalComponentStorage allocate(MemoryScope scope, int capacity) {
        var arena = scope.allocateArena(capacity * BYTES_PER_ROW)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        return GenerationalComponentStorage.allocate(arena, capacity,
                List.of(ArenaColumnType.FLOAT, ArenaColumnType.FLOAT, ArenaColumnType.INT))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void same(GenerationalComponentStorage scalar, GenerationalComponentStorage vector,
            long[] a, long[] b) {
        assertEquals(scalar.size(), vector.size());
        for (int i = 0; i < a.length; i++) {
            for (int field = 0; field < 2; field++) {
                // Canonicalize NaN payloads, preserve signed zero and every finite bit.
                assertEquals(Float.floatToIntBits(scalar.getFloat(a[i], field)),
                        Float.floatToIntBits(vector.getFloat(b[i], field)));
            }
        }
        assertEquals(Double.doubleToLongBits(scalar.sumFloat(0)), Double.doubleToLongBits(vector.sumFloat(0)));
    }

    @Test
    void matchesScalarOnBothBackendsAcrossVectorBoundariesAndAliasing() {
        int lanes = VectorFloatKernels.lanes();
        assertTrue(lanes > 0);
        for (var backend : MemoryBackend.values()) {
            for (int count : new int[]{0, 1, lanes - 1, lanes, lanes + 1, 2 * lanes + 3, 257}) {
                int capacity = count + 3;
                var budget = new MemoryBudget(2L * capacity * BYTES_PER_ROW);
                try (var scope = new MemoryScope(budget, backend)) {
                    var scalar = allocate(scope, capacity);
                    var vector = allocate(scope, capacity);
                    var a = new long[count];
                    var b = new long[count];
                    var random = new Random(SEED);
                    for (int i = 0; i < count; i++) {
                        a[i] = scalar.tryAcquire();
                        b[i] = vector.tryAcquire();
                        for (int field = 0; field < 2; field++) {
                            float value = i < SPECIAL.length ? SPECIAL[(i + field) % SPECIAL.length]
                                    : Float.intBitsToFloat(random.nextInt());
                            scalar.setFloat(a[i], field, value);
                            vector.setFloat(b[i], field, value);
                        }
                    }
                    for (float scale : new float[]{0.0f, -0.0f, 0.125f, -2.0f, Float.NaN, Float.POSITIVE_INFINITY}) {
                        scalar.addFloat(0, scale);
                        VectorFloatKernels.addFloat(vector, 0, scale);
                        same(scalar, vector, a, b);
                        scalar.addScaledFloat(0, 1, scale);
                        VectorFloatKernels.addScaledFloat(vector, 0, 1, scale);
                        same(scalar, vector, a, b);
                        scalar.addScaledFloat(1, 1, scale);
                        VectorFloatKernels.addScaledFloat(vector, 1, 1, scale);
                        same(scalar, vector, a, b);
                    }
                    // Release one live row, ensure a dense swap doesn't change kernel semantics.
                    if (count > 0) {
                        assertTrue(scalar.release(a[0]));
                        assertTrue(vector.release(b[0]));
                        scalar.addFloat(0, 1);
                        VectorFloatKernels.addFloat(vector, 0, 1);
                        same(scalar, vector, java.util.Arrays.copyOfRange(a, 1, count),
                                java.util.Arrays.copyOfRange(b, 1, count));
                    }
                    assertEquals(0.0f, vector.getFloat(vector.tryAcquire(), 0));
                }
                assertEquals(0, budget.snapshot().activeReservations());
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void validationPrecedesWritesAndChecksOwnerEvenOnHeap() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(4L * BYTES_PER_ROW);
            var scope = new MemoryScope(budget, backend);
            var storage = allocate(scope, 4);
            try {
                long handle = storage.tryAcquire();
                storage.setFloat(handle, 0, 3.0f);
                assertThrows(IllegalArgumentException.class, () -> VectorFloatKernels.addFloat(storage, 2, 1));
                assertThrows(IllegalArgumentException.class, () -> VectorFloatKernels.addScaledFloat(storage, 0, 2, 1));
                assertThrows(IndexOutOfBoundsException.class, () -> VectorFloatKernels.addScaledFloat(storage, 0, 3, 1));
                assertEquals(3.0f, storage.getFloat(handle, 0));
                for (Runnable action : List.<Runnable>of(() -> VectorFloatKernels.addFloat(storage, 0, 1),
                        () -> VectorFloatKernels.addScaledFloat(storage, 0, 0, 1))) {
                    var task = new FutureTask<Void>(action, null);
                    new Thread(task).start();
                    assertInstanceOf(WrongThreadException.class,
                            assertThrows(ExecutionException.class, () -> task.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                scope.close();
            }
            assertThrows(IllegalStateException.class, () -> VectorFloatKernels.addFloat(storage, 0, 1));
            assertThrows(IllegalStateException.class, () -> VectorFloatKernels.addScaledFloat(storage, 0, 0, 1));
        }
    }

    @Test
    void explicitVectorJvmReportsResolvedModuleWithoutChangingScalarContract() {
        assertTrue(io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities.capture()
                .vectorModuleResolved());
        assertTrue(VectorFloatKernels.lanes() > 0);
    }

    @Test
    void explicitProviderSelectionUsesTheSameConfinedStorage() {
        var provider = VectorFloatKernels.provider();
        var selected = FloatKernels.select(FloatKernels.Mode.VECTOR,
                io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities.capture(),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(provider))
                .ok().toOptional().orElseThrow();
        assertSameProvider(provider, selected);
        int count = VectorFloatKernels.lanes() + 1;
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2L * count * BYTES_PER_ROW);
            try (var scope = new MemoryScope(budget, backend)) {
                var scalar = allocate(scope, count);
                var vector = allocate(scope, count);
                var a = new long[count];
                var b = new long[count];
                for (int i = 0; i < count; i++) {
                    a[i] = scalar.tryAcquire();
                    b[i] = vector.tryAcquire();
                    scalar.setFloat(a[i], 1, i);
                    vector.setFloat(b[i], 1, i);
                }
                FloatKernels.scalar().add(scalar, 0, 3);
                selected.add(vector, 0, 3);
                FloatKernels.scalar().addScaled(scalar, 0, 1, 0.5f);
                selected.addScaled(vector, 0, 1, 0.5f);
                same(scalar, vector, a, b);
                assertEquals(FloatKernels.scalar().sum(scalar, 0), selected.sum(vector, 0));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    private static void assertSameProvider(FloatKernels expected, FloatKernels actual) {
        org.junit.jupiter.api.Assertions.assertSame(expected, actual);
        assertEquals(FloatKernels.Mode.VECTOR, actual.mode());
    }
}
