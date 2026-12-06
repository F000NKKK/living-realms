package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.List;
import java.util.UUID;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

final class IdentityTest {

    @Test
    void parsesCanonicalIdsAndRejectsInvalidInput() {
        var id = new NamespacedId("livingrealms", "spatial/road");
        assertEquals("livingrealms", id.namespace());
        assertEquals("spatial/road", id.path());
        assertEquals("livingrealms:spatial/road", id.toString());
        assertEquals(ok(id), NamespacedId.parse(id.toString()));
        assertEquals(err(new InvalidNamespacedId(none())), NamespacedId.parse(null));
        for (String invalid : List.of("", "x", ":x", "x:", "X:x", "x:X", "x:y:z", "x:y z")) {
            assertEquals(err(new InvalidNamespacedId(some(invalid))), NamespacedId.parse(invalid));
        }
        assertThrows(NullPointerException.class, () -> new NamespacedId(null, "x"));
        assertThrows(NullPointerException.class, () -> new NamespacedId("x", null));
        assertThrows(IllegalArgumentException.class, () -> new NamespacedId("X", "x"));
        assertThrows(IllegalArgumentException.class, () -> new NamespacedId("x", "X"));
        assertThrows(NullPointerException.class, () -> new InvalidNamespacedId(null));
        var error = new InvalidNamespacedId(some("bad"));
        assertEquals(some("bad"), error.input());
        assertEquals("livingrealms:identity/invalid_id", error.descriptor().code().value());
    }

    @Test
    void ordersIdsByNamespaceThenPath() {
        var a = new NamespacedId("a", "z");
        var b = new NamespacedId("b", "a");
        var c = new NamespacedId("a", "a");
        assertTrue(a.compareTo(b) < 0);
        assertTrue(b.compareTo(a) > 0);
        assertTrue(a.compareTo(c) > 0);
        assertTrue(c.compareTo(a) < 0);
        assertEquals(0, a.compareTo(a));
    }

    @Test
    void revisionsNeverWrapAndRejectNegativeValues() {
        assertEquals(0L, Revision.INITIAL.value());
        assertEquals(ok(Revision.INITIAL), Revision.of(0));
        assertEquals(ok(new Revision(1)), Revision.INITIAL.next());
        assertEquals(err(new InvalidRevision(-1)), Revision.of(-1));
        assertThrows(IllegalArgumentException.class, () -> new Revision(-1));
        var max = new Revision(Long.MAX_VALUE);
        assertEquals(ok(max), new Revision(Long.MAX_VALUE - 1).next());
        assertEquals(err(new RevisionExhausted(max)), max.next());
        assertTrue(max.compareTo(Revision.INITIAL) > 0);
        assertTrue(Revision.INITIAL.compareTo(max) < 0);
        assertEquals(0, max.compareTo(max));
        assertEquals(-1L, new InvalidRevision(-1).value());
        assertEquals("livingrealms:identity/invalid_revision",
                new InvalidRevision(-1).descriptor().code().value());
        assertEquals(max, new RevisionExhausted(max).revision());
        assertEquals("livingrealms:identity/revision_exhausted",
                new RevisionExhausted(max).descriptor().code().value());
        assertThrows(NullPointerException.class, () -> new RevisionExhausted(null));
    }

    @Test
    void handlesDistinguishSlotAndGeneration() {
        assertEquals(0L, new EntityHandle(0, 0).packed());
        var handle = new EntityHandle(7, 3);
        assertEquals(7, handle.index());
        assertEquals(3, handle.generation());
        assertEquals(0x0000000300000007L, handle.packed());
        assertEquals(0x7fffffff7fffffffL, new EntityHandle(Integer.MAX_VALUE, Integer.MAX_VALUE).packed());
        assertNotEquals(handle.packed(), new EntityHandle(3, 7).packed());
        assertThrows(IllegalArgumentException.class, () -> new EntityHandle(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EntityHandle(0, -1));
    }

    @Test
    @Timeout(20)
    void randomGeneratorSupportsConcurrentCallers() throws Exception {
        var generator = IdGenerator.random();
        var pool = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<java.util.concurrent.Future<List<UUID>>>();
            for (int i = 0; i < 4; i++) {
                tasks.add(pool.submit(() -> {
                    var values = new ArrayList<UUID>();
                    for (int j = 0; j < 256; j++) {
                        values.add(generator.next());
                    }
                    return values;
                }));
            }
            var unique = new HashSet<UUID>();
            for (var task : tasks) {
                for (UUID id : task.get(5, TimeUnit.SECONDS)) {
                    assertEquals(4, id.version());
                    assertTrue(unique.add(id));
                }
            }
            assertEquals(1024, unique.size());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
        UUID fixed = new UUID(0, 1);
        IdGenerator injected = () -> fixed;
        assertEquals(fixed, injected.next());
    }
}
