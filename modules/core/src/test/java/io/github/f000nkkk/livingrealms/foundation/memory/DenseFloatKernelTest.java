package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class DenseFloatKernelTest {

    private static final int CAPACITY = 4;
    private static final int BYTES = 128;

    @Test
    void kernelsUseOnlyLiveRowsAndFollowSwapRemoval() {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var store = GenerationalComponentStorage.allocate(arena, CAPACITY,
                        List.of(ArenaColumnType.FLOAT, ArenaColumnType.FLOAT, ArenaColumnType.INT))
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                store.addFloat(0, 3);
                store.addScaledFloat(0, 1, 2);
                assertEquals(0.0, store.sumFloat(0));
                long a = store.tryAcquire();
                long b = store.tryAcquire();
                long c = store.tryAcquire();
                store.setFloat(a, 0, 1);
                store.setFloat(b, 0, 200);
                store.setFloat(c, 0, 3);
                store.setFloat(a, 1, 4);
                store.setFloat(c, 1, -2);
                assertTrue(store.release(b));
                store.addFloat(0, 2);
                store.addScaledFloat(0, 1, 0.5f);
                assertEquals(5.0f, store.getFloat(a, 0));
                assertEquals(4.0f, store.getFloat(c, 0));
                assertEquals(9.0, store.sumFloat(0));
                store.addScaledFloat(0, 0, 2);
                assertEquals(27.0, store.sumFloat(0));
                assertEquals(15.0f, store.getFloat(a, 0));
                assertEquals(12.0f, store.getFloat(c, 0));
                assertEquals(2.0, store.sumFloat(1));
                assertThrows(IllegalArgumentException.class, () -> store.addFloat(2, 1));
                assertThrows(IllegalArgumentException.class, () -> store.addScaledFloat(0, 2, 1));
                assertThrows(IndexOutOfBoundsException.class, () -> store.addScaledFloat(0, 3, 1));
                assertThrows(IllegalArgumentException.class, () -> store.sumFloat(2));
                assertEquals(27.0, store.sumFloat(0));
                long reused = store.tryAcquire();
                assertEquals(0.0f, store.getFloat(reused, 0));
                assertEquals(27.0, store.sumFloat(0));
            }
        }
    }

    @Test
    void ownerAndLifetimeCheckedEvenWhenEmpty() throws Exception {
        var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP);
        var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        var store = GenerationalComponentStorage.allocate(arena, CAPACITY, List.of(ArenaColumnType.FLOAT))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var pool = Executors.newSingleThreadExecutor();
        try {
            for (Runnable operation : List.<Runnable>of(() -> store.addFloat(0, 1),
                    () -> store.addScaledFloat(0, 0, 1), () -> store.sumFloat(0))) {
                var future = pool.submit(operation);
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> future.get(5, TimeUnit.SECONDS)).getCause());
            }
        } finally {
            pool.shutdownNow();
            scope.close();
        }
        assertThrows(IllegalStateException.class, () -> store.addFloat(0, 1));
        assertThrows(IllegalStateException.class, () -> store.addScaledFloat(0, 0, 1));
        assertThrows(IllegalStateException.class, () -> store.sumFloat(0));
    }
}
