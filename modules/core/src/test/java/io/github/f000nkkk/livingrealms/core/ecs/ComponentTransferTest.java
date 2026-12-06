package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ComponentTransferTest {

    private static final int BYTES = 1024;
    private static final int RETAINED = 1;

    private static NamespacedId id(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id("a"), 1,
                List.of(new ComponentField(id("old"), ArenaColumnType.INT))));
        builder.register(new ComponentSchema(id("b"), 1, Arrays.stream(ArenaColumnType.values())
                .map(type -> new ComponentField(id(type.name().toLowerCase(Locale.ROOT)), type)).toList()));
        builder.register(new ComponentSchema(id("c"), 1,
                List.of(new ComponentField(id("new"), ArenaColumnType.LONG))));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout layout(ComponentTypeRegistry catalog, String... ids) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog,
                Arrays.stream(ids).map(ComponentTransferTest::id).toList()));
    }

    private static void write(ArchetypeChunk chunk, int row) {
        chunk.setByte(row, RETAINED, 0, Byte.MIN_VALUE);
        chunk.setShort(row, RETAINED, 1, Short.MAX_VALUE);
        chunk.setInt(row, RETAINED, 2, Integer.MIN_VALUE);
        chunk.setLong(row, RETAINED, 3, Long.MAX_VALUE);
        chunk.setFloat(row, RETAINED, 4, -0.0f);
        chunk.setDouble(row, RETAINED, 5, Double.NEGATIVE_INFINITY);
    }

    private static void check(ArchetypeChunk chunk, int row) {
        assertEquals(Byte.MIN_VALUE, chunk.getByte(row, RETAINED, 0));
        assertEquals(Short.MAX_VALUE, chunk.getShort(row, RETAINED, 1));
        assertEquals(Integer.MIN_VALUE, chunk.getInt(row, RETAINED, 2));
        assertEquals(Long.MAX_VALUE, chunk.getLong(row, RETAINED, 3));
        assertEquals(Float.floatToRawIntBits(-0.0f),
                Float.floatToRawIntBits(chunk.getFloat(row, RETAINED, 4)));
        assertEquals(Double.NEGATIVE_INFINITY, chunk.getDouble(row, RETAINED, 5));
    }

    @Test
    void retainedColumnsCopyAcrossIndependentArenasAndBackends() {
        for (var sourceBackend : MemoryBackend.values()) {
            for (var targetBackend : MemoryBackend.values()) {
                var budget = new MemoryBudget(3 * BYTES);
                try (var registryScope = new MemoryScope(budget);
                     var sourceScope = new MemoryScope(budget, sourceBackend);
                     var targetScope = new MemoryScope(budget, targetBackend)) {
                    var registryArena = registryScope.allocateArena(BYTES)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var registry = EntityRegistry.allocate(registryArena, 4)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var sourceArena = sourceScope.allocateArena(BYTES)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var targetArena = targetScope.allocateArena(BYTES)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var catalog = catalog();
                    var from = layout(catalog, "a", "b");
                    var to = layout(catalog, "b", "c");
                    var source = ArchetypeChunk.allocate(sourceArena, registry, from, 3)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var target = ArchetypeChunk.allocate(targetArena, registry, to, 3)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    long a = registry.tryCreateLocal();
                    long b = registry.tryCreateLocal();
                    assertEquals(0, source.tryAppend(a));
                    assertEquals(1, source.tryAppend(b));
                    assertEquals(0, target.tryAppend(b));
                    assertEquals(1, target.tryAppend(a));
                    write(source, 1);
                    source.setInt(1, 0, 0, 93);
                    target.setInt(1, RETAINED, 2, 77);
                    var plan = ArchetypeTransition.plan(from, to);
                    source.transferRetainedTo(1, target, 0, plan);
                    check(source, 1);
                    check(target, 0);
                    assertEquals(0L, target.getLong(0, 2, 0));
                    assertEquals(77, target.getInt(1, RETAINED, 2));
                    assertEquals(93, source.getInt(1, 0, 0));
                    assertEquals(b, target.handleAt(0));
                    assertEquals(2, source.size());
                    assertEquals(2, target.size());
                    assertThrows(IllegalArgumentException.class,
                            () -> source.transferRetainedTo(1, target, 1, plan));
                    assertThrows(IllegalArgumentException.class,
                            () -> source.transferRetainedTo(1, target, 0, ArchetypeTransition.plan(to, to)));
                    assertThrows(IllegalArgumentException.class,
                            () -> source.transferRetainedTo(1, target, 0, ArchetypeTransition.plan(from, from)));
                    assertThrows(NullPointerException.class,
                            () -> source.transferRetainedTo(1, null, 0, plan));
                    assertThrows(NullPointerException.class,
                            () -> source.transferRetainedTo(1, target, 0, null));
                    assertThrows(IndexOutOfBoundsException.class,
                            () -> source.transferRetainedTo(2, target, 0, plan));
                    assertThrows(IndexOutOfBoundsException.class,
                            () -> source.transferRetainedTo(1, target, 2, plan));
                    check(target, 0);
                    // Reverse transfer uses the same entity but different physical offsets.
                    target.transferRetainedTo(0, source, 1, ArchetypeTransition.plan(to, from));
                    check(source, 1);
                    assertTrue(registry.destroyLocal(b));
                    assertThrows(IllegalArgumentException.class,
                            () -> source.transferRetainedTo(1, target, 0, plan));
                }
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void equalPackedHandlesFromDifferentRegistriesCannotTransfer() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var first = EntityRegistry.allocate(arena, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var second = EntityRegistry.allocate(arena, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var layout = layout(catalog());
            var a = ArchetypeChunk.allocate(arena, first, layout, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var b = ArchetypeChunk.allocate(arena, second, layout, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long left = first.tryCreateLocal();
            long right = second.tryCreateLocal();
            assertEquals(left, right);
            a.tryAppend(left);
            b.tryAppend(right);
            assertThrows(IllegalArgumentException.class,
                    () -> a.transferRetainedTo(0, b, 0, ArchetypeTransition.plan(layout, layout)));
            // A valid empty-layout transition copies no fields.
            a.transferRetainedTo(0, a, 0, ArchetypeTransition.plan(layout, layout));
            assertEquals(left, a.handleAt(0));
        }
    }
}
