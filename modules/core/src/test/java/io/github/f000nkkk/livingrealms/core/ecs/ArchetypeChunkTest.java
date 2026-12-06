package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ArchetypeChunkTest {

    private static final int BYTES = 512;
    private static final int CAPACITY = 3;

    private static ArchetypeLayout layout(boolean tagOnly) {
        var id = new NamespacedId("livingrealms", "data");
        var builder = new ComponentTypeRegistry.Builder();
        var fields = java.util.Arrays.stream(ArenaColumnType.values())
                .map(type -> new ComponentField(new NamespacedId("livingrealms",
                        type.name().toLowerCase(java.util.Locale.ROOT)), type)).toList();
        builder.register(new ComponentSchema(id, 1, tagOnly ? List.of() : fields));
        return new ArchetypeLayout(ArchetypeSignature.of(builder.build(Revision.INITIAL), List.of(id)));
    }

    private static void write(ArchetypeChunk chunk, int row, int value) {
        chunk.setByte(row, 0, 0, (byte) value);
        chunk.setShort(row, 0, 1, (short) (value * 10));
        chunk.setInt(row, 0, 2, value * 100);
        chunk.setLong(row, 0, 3, value * 1000L);
        chunk.setFloat(row, 0, 4, value * 0.5f);
        chunk.setDouble(row, 0, 5, value * 0.25);
    }

    private static void check(ArchetypeChunk chunk, int row, int value) {
        assertEquals((byte) value, chunk.getByte(row, 0, 0));
        assertEquals((short) (value * 10), chunk.getShort(row, 0, 1));
        assertEquals(value * 100, chunk.getInt(row, 0, 2));
        assertEquals(value * 1000L, chunk.getLong(row, 0, 3));
        assertEquals(value * 0.5f, chunk.getFloat(row, 0, 4));
        assertEquals(value * 0.25, chunk.getDouble(row, 0, 5));
    }

    @Test
    void denseRowsMoveTogetherAndNewRowsAreZeroed() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = EntityRegistry.allocate(arena, 5)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var layout = layout(false);
                var chunk = ArchetypeChunk.allocate(arena, registry, layout, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(layout, chunk.layout());
                assertEquals(CAPACITY, chunk.capacity());
                assertEquals(0, chunk.size());
                long a = registry.tryCreateLocal();
                long b = registry.tryCreateLocal();
                long c = registry.tryCreateLocal();
                long d = registry.tryCreateLocal();
                assertEquals(ArchetypeChunk.ABSENT_ROW, chunk.indexOf(a));
                assertEquals(ArchetypeChunk.ABSENT_ROW, chunk.tryAppend(-1));
                assertEquals(0, chunk.tryAppend(a));
                assertEquals(ArchetypeChunk.ABSENT_ROW, chunk.tryAppend(a));
                assertEquals(1, chunk.tryAppend(b));
                assertEquals(2, chunk.tryAppend(c));
                assertEquals(ArchetypeChunk.ABSENT_ROW, chunk.tryAppend(d));
                check(chunk, 0, 0);
                write(chunk, 0, 11);
                write(chunk, 1, 22);
                write(chunk, 2, 33);
                assertEquals(2, chunk.indexOf(c));
                assertEquals(c, chunk.removeAt(1));
                assertEquals(2, chunk.size());
                assertEquals(c, chunk.handleAt(1));
                assertEquals(ArchetypeChunk.ABSENT_ROW, chunk.indexOf(b));
                check(chunk, 0, 11);
                check(chunk, 1, 33);
                assertEquals(2, chunk.tryAppend(d));
                check(chunk, 2, 0);
                assertEquals(GenerationalSlots.NO_HANDLE, chunk.removeAt(2));
                assertThrows(IndexOutOfBoundsException.class, () -> chunk.handleAt(2));
                assertThrows(IndexOutOfBoundsException.class, () -> chunk.removeAt(-1));
                assertThrows(IllegalArgumentException.class, () -> chunk.setInt(0, 0, 0, 99));
                assertThrows(IndexOutOfBoundsException.class, () -> chunk.getFloat(0, 0, 6));
                check(chunk, 0, 11);
                // Simulates incorrect external destruction; chunk detects stale access.
                assertTrue(registry.destroyLocal(a));
                assertEquals(ArchetypeChunk.ABSENT_ROW, chunk.indexOf(a));
                assertThrows(IllegalStateException.class, () -> chunk.getByte(0, 0, 0));
                assertEquals(c, chunk.removeAt(0));
                assertEquals(c, chunk.handleAt(0));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationIsAtomicAndTagOnlyRowsWork() {
        try (var scope = new MemoryScope(new MemoryBudget(64))) {
            var arena = scope.allocateArena(64).unwrapOrElse(error -> { throw new AssertionError(error); });
            var registry = EntityRegistry.allocate(arena, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            int before = arena.usedBytes();
            assertTrue(ArchetypeChunk.allocate(arena, registry, layout(false), 20).isErr());
            assertEquals(before, arena.usedBytes());
            var tag = ArchetypeChunk.allocate(arena, registry, layout(true), 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long a = registry.tryCreateLocal();
            long b = registry.tryCreateLocal();
            assertEquals(0, tag.tryAppend(a));
            assertEquals(1, tag.tryAppend(b));
            assertEquals(b, tag.removeAt(0));
            assertEquals(b, tag.handleAt(0));
            assertEquals(GenerationalSlots.NO_HANDLE, tag.removeAt(0));
            assertEquals(0, tag.size());
        }
    }
}
