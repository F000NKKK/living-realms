package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.registry.DuplicateRegistryEntry;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ComponentTypeRegistryTest {

    private static NamespacedId id(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static ComponentField field(String path, ArenaColumnType type) {
        return new ComponentField(id(path), type);
    }

    @Test
    void schemaCopiesFieldsAndRequiresExplicitMigrationForChanges() {
        var x = field("x", ArenaColumnType.FLOAT);
        var y = field("y", ArenaColumnType.LONG);
        var mutable = new ArrayList<>(List.of(x, y));
        var schema = new ComponentSchema(id("position"), 1, mutable);
        mutable.clear();
        assertEquals(List.of(x, y), schema.fields());
        assertEquals(12L, schema.rowBytes());
        assertEquals(List.of(ArenaColumnType.FLOAT, ArenaColumnType.LONG), schema.columnTypes());
        assertTrue(schema.isCompatibleWith(new ComponentSchema(id("position"), 1, List.of(x, y))));
        assertFalse(schema.isCompatibleWith(new ComponentSchema(id("position"), 2, List.of(x, y))));
        assertFalse(schema.isCompatibleWith(new ComponentSchema(id("position"), 1, List.of(y, x))));
        assertFalse(schema.isCompatibleWith(new ComponentSchema(id("other"), 1, List.of(x, y))));
        assertFalse(schema.isCompatibleWith(new ComponentSchema(id("position"), 1,
                List.of(field("x", ArenaColumnType.INT), y))));
        assertThrows(NullPointerException.class, () -> schema.isCompatibleWith(null));
        assertThrows(UnsupportedOperationException.class, () -> schema.fields().clear());
        assertEquals(0, new ComponentSchema(id("tag"), 1, List.of()).rowBytes());
    }

    @Test
    void invalidTrustedDescriptorsAreRejected() {
        var x = field("x", ArenaColumnType.FLOAT);
        assertThrows(NullPointerException.class, () -> new ComponentField(null, ArenaColumnType.INT));
        assertThrows(NullPointerException.class, () -> new ComponentField(id("x"), null));
        assertThrows(NullPointerException.class, () -> new ComponentSchema(null, 1, List.of()));
        assertThrows(NullPointerException.class, () -> new ComponentSchema(id("test"), 1, null));
        assertThrows(IllegalArgumentException.class, () -> new ComponentSchema(id("test"), 0, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ComponentSchema(id("test"), 1, List.of(x, field("x", ArenaColumnType.INT))));
        assertThrows(IllegalArgumentException.class, () -> new ComponentType(-1,
                new ComponentSchema(id("tag"), 1, List.of())));
        assertThrows(NullPointerException.class, () -> new ComponentType(0, null));
    }

    @Test
    void ordinalsAreSortedAndSnapshotsDoNotChange() {
        var a = new ComponentSchema(id("a"), 1, List.of());
        var b = new ComponentSchema(id("b"), 1, List.of(field("value", ArenaColumnType.INT)));
        var c = new ComponentSchema(new NamespacedId("addon", "c"), 1, List.of());
        var builder = new ComponentTypeRegistry.Builder();
        var empty = builder.build(Revision.INITIAL);
        assertEquals(0, empty.size());
        assertTrue(empty.find(a.id()).isNone());
        assertThrows(NullPointerException.class, () -> builder.register(null));
        assertEquals(ok(), builder.register(b));
        assertEquals(ok(), builder.register(a));
        assertEquals(err(new DuplicateRegistryEntry(a.id())), builder.register(a));
        assertEquals(err(new DuplicateRegistryEntry(a.id())),
                builder.register(new ComponentSchema(a.id(), 2, List.of())));
        var first = builder.build(new Revision(1));
        assertEquals(new Revision(1), first.revision());
        assertEquals(2, first.size());
        assertEquals(new ComponentType(0, a), first.at(0));
        assertEquals(new ComponentType(1, b), first.at(1));
        assertEquals(first.at(1), first.find(b.id()).unwrapOrElse(() -> { throw new AssertionError(); }));
        assertTrue(first.find(c.id()).isNone());
        assertThrows(NullPointerException.class, () -> first.find(null));
        assertThrows(IndexOutOfBoundsException.class, () -> first.at(2));
        assertThrows(UnsupportedOperationException.class, () -> first.types().clear());
        assertEquals(ok(), builder.register(c));
        var second = builder.build(new Revision(2));
        assertEquals(List.of(new ComponentType(0, c), new ComponentType(1, a), new ComponentType(2, b)),
                second.types());
        assertEquals(2, first.size());
        var reverse = new ComponentTypeRegistry.Builder();
        reverse.register(c);
        reverse.register(a);
        reverse.register(b);
        assertEquals(second.types(), reverse.build(new Revision(2)).types());
    }
}
