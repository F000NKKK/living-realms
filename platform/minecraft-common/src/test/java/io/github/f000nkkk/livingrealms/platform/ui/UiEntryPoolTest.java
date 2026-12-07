package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiEntryPoolTest {

    @Test
    void reusesReleasedEntriesAndCreatesOnlyAtNewPeak() {
        var created = new AtomicInteger();
        var pool = new UiEntryPool<>(() -> {
            created.incrementAndGet();
            return new Object();
        });
        var first = pool.acquire();
        var second = pool.acquire();
        assertNotSame(first, second);
        pool.release(first);
        pool.release(second);
        for (int i = 0; i < 1000; i++) {
            assertSame(second, pool.acquire());
            assertSame(first, pool.acquire());
            pool.release(first);
            pool.release(second);
        }
        assertEquals(2, created.get());
    }

    @Test
    void rejectsNullContracts() {
        assertThrows(NullPointerException.class, () -> new UiEntryPool<Object>(null));
        var pool = new UiEntryPool<>(Object::new);
        assertThrows(NullPointerException.class, () -> pool.release(null));
    }
}
