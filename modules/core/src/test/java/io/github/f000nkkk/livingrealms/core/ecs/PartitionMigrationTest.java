package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PartitionMigrationTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final int CAPACITY = 2;
    private static final int REGISTRY_BYTES = 512;
    private static final int DIRECTORY_BYTES = 256;
    private static final int TOTAL = 1024;
    private static final int DATA_ORDINAL = 0;
    private static final int TAG_ORDINAL = 1;

    private static NamespacedId id(String name) {
        return new NamespacedId("livingrealms", name);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(id("byte"), ArenaColumnType.BYTE),
                new ComponentField(id("short"), ArenaColumnType.SHORT),
                new ComponentField(id("int"), ArenaColumnType.INT),
                new ComponentField(id("long"), ArenaColumnType.LONG),
                new ComponentField(id("float"), ArenaColumnType.FLOAT),
                new ComponentField(id("double"), ArenaColumnType.DOUBLE))));
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static void write(EcsStorage store, long h) {
        store.setByte(h, DATA_ORDINAL, 0, (byte) -12);
        store.setShort(h, DATA_ORDINAL, 1, (short) 1234);
        store.setInt(h, DATA_ORDINAL, 2, -123456);
        store.setLong(h, DATA_ORDINAL, 3, Long.MAX_VALUE);
        store.setFloat(h, DATA_ORDINAL, 4, -1.25f);
        store.setDouble(h, DATA_ORDINAL, 5, 3.125);
    }

    private static void verify(EcsStorage store, long h) {
        assertTrue(store.hasComponent(h, TAG_ORDINAL));
        assertEquals((byte) -12, store.getByte(h, DATA_ORDINAL, 0));
        assertEquals((short) 1234, store.getShort(h, DATA_ORDINAL, 1));
        assertEquals(-123456, store.getInt(h, DATA_ORDINAL, 2));
        assertEquals(Long.MAX_VALUE, store.getLong(h, DATA_ORDINAL, 3));
        assertEquals(-1.25f, store.getFloat(h, DATA_ORDINAL, 4));
        assertEquals(3.125, store.getDouble(h, DATA_ORDINAL, 5));
    }

    private static PartitionRef register(PartitionRegistry registry, String name) {
        return registry.register(id(name)).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog, long limit) {
        return registry.openStorage(ref, budget, backend, REGISTRY_BYTES, CAPACITY, catalog, limit)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EntityRef create(EcsStorage store, ArchetypeLayout layout) {
        long h = store.tryCreateLocal(layout, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
        return store.referenceLocal(h).unwrapOrElse(() -> { throw new AssertionError(); });
    }

    @Test
    void exactPayloadMovesBetweenPartitionsAndExpectedRejectionsPreserveSource() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(DIRECTORY_BYTES + 4L * TOTAL);
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA, TAG)));
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 5).unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = register(registry, "a");
                var b = register(registry, "b");
                var limited = register(registry, "limited");
                var incompatible = register(registry, "incompatible");
                var missing = register(registry, "missing");
                var source = open(registry, a, budget, backend, catalog, TOTAL);
                var target = open(registry, b, budget, backend, catalog, TOTAL);
                open(registry, limited, budget, backend, catalog, REGISTRY_BYTES);
                open(registry, incompatible, budget, backend, catalog(), TOTAL);
                var entity = create(source, layout);
                write(source, entity.handle());
                assertThrows(NullPointerException.class, () -> registry.migrate(null, b, CAPACITY));
                assertThrows(NullPointerException.class, () -> registry.migrate(entity, null, CAPACITY));
                assertThrows(IllegalArgumentException.class, () -> registry.migrate(entity, b, 0));
                assertEquals(err(PartitionMigrationError.SOURCE_NOT_FOUND),
                        registry.migrate(new EntityRef(UUID.randomUUID(), entity.handle()), b, CAPACITY));
                assertEquals(err(PartitionMigrationError.DESTINATION_NOT_FOUND), registry.migrate(entity, missing, CAPACITY));
                assertEquals(err(PartitionMigrationError.SAME_PARTITION), registry.migrate(entity, a, CAPACITY));
                assertEquals(err(PartitionMigrationError.INCOMPATIBLE_CATALOG), registry.migrate(entity, incompatible, CAPACITY));
                assertEquals(err(PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED), registry.migrate(entity, limited, CAPACITY));
                var first = create(target, layout);
                var second = create(target, layout);
                assertEquals(err(PartitionMigrationError.DESTINATION_FULL), registry.migrate(entity, b, CAPACITY));
                verify(source, entity.handle());
                assertEquals(1, source.size());
                assertEquals(2, target.size());
                assertTrue(target.destroyLocal(second.handle()));
                var moved = registry.migrate(entity, b, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertFalse(source.isLive(entity));
                assertTrue(registry.route(entity).isNone());
                assertEquals(b, registry.route(moved).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertEquals(err(PartitionMigrationError.SOURCE_NOT_FOUND), registry.migrate(entity, b, CAPACITY));
                assertTrue(target.isLive(first));
                verify(target, moved.handle());
                assertEquals(0, source.size());
                assertEquals(2, target.size());
                var back = registry.migrate(moved, a, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                verify(source, back.handle());
                assertTrue(registry.route(moved).isNone());
                assertEquals(a, registry.route(back).unwrapOrElse(() -> { throw new AssertionError(); }));
                assertTrue(source.destroyLocal(back.handle()));
                assertTrue(target.destroyLocal(first.handle()));
                for (var ref : List.of(a, b, limited, incompatible)) {
                    assertTrue(registry.closeStorage(ref));
                }
                assertEquals(DIRECTORY_BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void injectedCopyFailureRollsBackNewAndExistingDestinationChunks() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2L * TOTAL);
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA, TAG)));
            try (var source = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, CAPACITY, catalog, TOTAL)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var target = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, CAPACITY, catalog, TOTAL)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var entity = create(source, layout);
                write(source, entity.handle());
                var failure = new IllegalStateException("Injected migration failure");
                long before = budget.reservedBytes();
                assertSame(failure, assertThrows(IllegalStateException.class,
                        () -> source.migrateTo(entity.handle(), target, CAPACITY, () -> { throw failure; })));
                assertEquals(0, target.chunkCount());
                assertEquals(before, budget.reservedBytes());
                verify(source, entity.handle());
                var existing = create(target, layout);
                before = budget.reservedBytes();
                assertSame(failure, assertThrows(IllegalStateException.class,
                        () -> source.migrateTo(entity.handle(), target, CAPACITY, () -> { throw failure; })));
                assertEquals(1, target.size());
                assertEquals(1, target.chunkCount());
                assertEquals(before, budget.reservedBytes());
                assertTrue(target.isLive(existing));
                verify(source, entity.handle());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
