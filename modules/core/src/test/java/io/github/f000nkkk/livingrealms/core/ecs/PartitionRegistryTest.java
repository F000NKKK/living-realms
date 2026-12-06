package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PartitionRegistryTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final int CAPACITY = 2;
    private static final int BYTES = 128;

    private static PartitionRef register(PartitionRegistry registry, NamespacedId name) {
        return registry.register(name).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void boundedNamesAndGenerationProtectAgainstStaleAndForeignReferences() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2L * BYTES);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var otherArena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var other = PartitionRegistry.allocate(otherArena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(CAPACITY, registry.capacity());
                assertEquals(0, registry.size());
                assertTrue(registry.snapshot().isEmpty());
                assertTrue(registry.find(A).isNone());
                var b = register(registry, B);
                var a = register(registry, A);
                var foreign = register(other, B);
                assertEquals(b.handle(), foreign.handle());
                assertNotEquals(b.registryId(), foreign.registryId());
                assertFalse(registry.isLive(foreign));
                assertFalse(registry.unregister(foreign));
                assertTrue(other.isLive(foreign));
                assertEquals(B, b.name());
                assertEquals(CAPACITY, registry.size());
                assertEquals(err(PartitionRegistrationError.DUPLICATE_NAME), registry.register(A));
                assertEquals(err(PartitionRegistrationError.CAPACITY_EXHAUSTED), registry.register(C));
                var snapshot = registry.snapshot();
                assertEquals(List.of(a, b), snapshot);
                assertThrows(UnsupportedOperationException.class, snapshot::clear);
                assertEquals(a, registry.find(A).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertTrue(registry.isLive(a));
                assertFalse(registry.isLive(new PartitionRef(a.registryId(), a.handle(), B)));
                assertTrue(registry.unregister(a));
                assertEquals(1, registry.size());
                assertFalse(registry.unregister(a));
                assertTrue(registry.find(A).isNone());
                var reused = register(registry, A);
                assertEquals((int) a.handle(), (int) reused.handle());
                assertNotEquals(a.handle(), reused.handle());
                assertFalse(registry.isLive(a));
                assertTrue(registry.isLive(reused));
                assertEquals(List.of(reused, b), registry.snapshot());
                assertEquals(List.of(a, b), snapshot);
                assertTrue(registry.unregister(reused));
                assertTrue(registry.unregister(b));
                assertEquals(0, registry.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void invalidConfigurationAndForeignOwnerOperationsReject() throws InterruptedException {
        var id = UUID.randomUUID();
        assertThrows(NullPointerException.class, () -> new PartitionRef(null, 0, A));
        assertThrows(NullPointerException.class, () -> new PartitionRef(id, 0, null));
        assertThrows(IllegalArgumentException.class, () -> new PartitionRef(id, -1, A));
        assertThrows(IllegalArgumentException.class, () -> new PartitionRef(id, Long.MIN_VALUE, A));
        var budget = new MemoryBudget(BYTES);
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        try (scope) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(PartitionRegistry.allocate(arena, 0).isErr());
            assertTrue(PartitionRegistry.allocate(arena, 100).isErr());
            assertEquals(0, arena.usedBytes());
            var registry = PartitionRegistry.allocate(arena, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var ref = register(registry, A);
            assertThrows(NullPointerException.class, () -> registry.register(null));
            assertThrows(NullPointerException.class, () -> registry.find(null));
            assertThrows(NullPointerException.class, () -> registry.isLive(null));
            for (Runnable operation : List.<Runnable>of(registry::size, registry::snapshot,
                    () -> registry.register(B), () -> registry.find(A),
                    () -> registry.isLive(ref), () -> registry.unregister(ref))) {
                var failure = new AtomicReference<Throwable>();
                var thread = new Thread(() -> {
                    try {
                        operation.run();
                    } catch (Throwable thrown) {
                        failure.set(thrown);
                    }
                });
                thread.start();
                thread.join();
                assertInstanceOf(WrongThreadException.class, failure.get());
            }
            scope.close();
            assertThrows(IllegalStateException.class, () -> registry.find(A));
            assertThrows(IllegalStateException.class, () -> registry.unregister(ref));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
