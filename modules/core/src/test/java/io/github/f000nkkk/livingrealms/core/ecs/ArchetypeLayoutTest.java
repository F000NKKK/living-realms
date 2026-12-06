package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

final class ArchetypeLayoutTest {

    private static NamespacedId id(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id("tag"), 1, List.of()));
        builder.register(new ComponentSchema(id("position"), 1, List.of(
                new ComponentField(id("x"), ArenaColumnType.FLOAT),
                new ComponentField(id("y"), ArenaColumnType.FLOAT))));
        builder.register(new ComponentSchema(id("flags"), 1, List.of(
                new ComponentField(id("state"), ArenaColumnType.BYTE),
                new ComponentField(id("value"), ArenaColumnType.LONG))));
        builder.register(new ComponentSchema(id("unused"), 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    @Test
    void signaturesAreCanonicalAndCatalogScoped() {
        var catalog = catalog();
        var a = ArchetypeSignature.of(catalog, List.of(id("tag"), id("flags"), id("position"), id("flags")));
        var b = ArchetypeSignature.of(catalog, List.of(id("position"), id("flags"), id("tag")));
        var subset = ArchetypeSignature.of(catalog, List.of(id("flags")));
        var missing = ArchetypeSignature.of(catalog, List.of(id("unused")));
        var empty = ArchetypeSignature.of(catalog, List.of());
        var foreign = ArchetypeSignature.of(catalog(), List.of(id("position"), id("flags"), id("tag")));
        assertEquals(catalog, a.catalog());
        assertEquals(3, a.size());
        assertEquals(0, a.ordinalAt(0));
        assertEquals(1, a.ordinalAt(1));
        assertEquals(2, a.ordinalAt(2));
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, subset);
        assertNotEquals(a, foreign);
        assertNotEquals(a, "not a signature");
        assertTrue(a.contains(2));
        assertFalse(a.contains(3));
        assertTrue(a.containsAll(b));
        assertTrue(a.containsAll(subset));
        assertTrue(a.containsAll(empty));
        assertFalse(a.containsAll(missing));
        assertFalse(a.containsAll(foreign));
        assertFalse(empty.containsAll(a));
        assertThrows(NullPointerException.class, () -> a.containsAll(null));
        assertThrows(NullPointerException.class, () -> ArchetypeSignature.of(null, List.of()));
        assertThrows(NullPointerException.class, () -> ArchetypeSignature.of(catalog, null));
        assertThrows(IllegalArgumentException.class, () -> ArchetypeSignature.of(catalog, List.of(id("unknown"))));
        assertThrows(IndexOutOfBoundsException.class, () -> a.ordinalAt(3));
    }

    @Test
    void mixedWidthLayoutMatchesActualArenaAdmissionAtNonzeroPrefix() {
        var signature = ArchetypeSignature.of(catalog(), List.of(id("flags"), id("position"), id("tag")));
        var layout = new ArchetypeLayout(signature);
        assertEquals(signature, layout.signature());
        assertEquals(List.of(ArenaColumnType.LONG, ArenaColumnType.BYTE, ArenaColumnType.LONG,
                ArenaColumnType.FLOAT, ArenaColumnType.FLOAT), layout.columnTypes());
        assertEquals(25, layout.rowBytes());
        assertEquals(1, layout.fieldColumn(0, 0));
        assertEquals(2, layout.fieldColumn(0, 1));
        assertEquals(3, layout.fieldColumn(1, 0));
        assertEquals(4, layout.fieldColumn(1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> layout.fieldColumn(2, 0));
        assertThrows(IllegalArgumentException.class, () -> layout.fieldColumn(3, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> layout.fieldColumn(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> layout.fieldColumn(0, 2));
        assertThrows(UnsupportedOperationException.class, () -> layout.columnTypes().clear());
        assertThrows(NullPointerException.class, () -> new ArchetypeLayout(null));
        assertThrows(IllegalArgumentException.class, () -> layout.requests(0));
        assertThrows(IllegalArgumentException.class, () -> layout.endOffset(0, 0));
        assertThrows(IllegalArgumentException.class, () -> layout.endOffset(-1, 1));
        assertEquals(88, layout.endOffset(3, 3));
        assertTrue(layout.fits(3, 3, 88));
        assertFalse(layout.fits(3, 3, 87));
        assertFalse(layout.fits(0, Integer.MAX_VALUE, Integer.MAX_VALUE));
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(88), backend)) {
                var arena = scope.allocateArena(88).unwrapOrElse(error -> { throw new AssertionError(error); });
                arena.allocateByteColumn(3).unwrapOrElse(error -> { throw new AssertionError(error); });
                var columns = arena.allocateBatch(layout.requests(3))
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(88, arena.usedBytes());
                assertEquals(5, columns.size());
                columns.longs(ArchetypeLayout.ENTITY_COLUMN).set(2, 123L);
                columns.bytes(layout.fieldColumn(0, 0)).set(2, (byte) 9);
                columns.longs(layout.fieldColumn(0, 1)).set(2, 999L);
                columns.floats(layout.fieldColumn(1, 1)).set(2, 4.5f);
                assertEquals(123L, columns.longs(0).get(2));
                assertEquals((byte) 9, columns.bytes(1).get(2));
                assertEquals(999L, columns.longs(2).get(2));
                assertEquals(4.5f, columns.floats(4).get(2));
            }
        }
    }

    @Test
    void emptyAndTagOnlyArchetypesStillStoreEntityHandles() {
        var catalog = catalog();
        for (var ids : List.of(List.<NamespacedId>of(), List.of(id("tag")))) {
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, ids));
            assertEquals(List.of(ArenaColumnType.LONG), layout.columnTypes());
            assertEquals(Long.BYTES, layout.rowBytes());
            assertEquals(24, layout.endOffset(0, 3));
        }
    }
}
