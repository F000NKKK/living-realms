package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ArchetypeTransitionTest {

    private static NamespacedId id(String path) {
        return new NamespacedId("livingrealms", path);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id("a"), 1, List.of(
                new ComponentField(id("value"), ArenaColumnType.BYTE))));
        builder.register(new ComponentSchema(id("b"), 1, List.of(
                new ComponentField(id("x"), ArenaColumnType.FLOAT),
                new ComponentField(id("y"), ArenaColumnType.LONG))));
        builder.register(new ComponentSchema(id("c"), 1, List.of()));
        builder.register(new ComponentSchema(id("d"), 1, List.of(
                new ComponentField(id("value"), ArenaColumnType.DOUBLE))));
        builder.register(new ComponentSchema(id("e"), 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout layout(ComponentTypeRegistry catalog, String... names) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog,
                java.util.Arrays.stream(names).map(ArchetypeTransitionTest::id).toList()));
    }

    @Test
    void mixedTransitionMapsColumnsDespiteDifferentPhysicalOffsets() {
        var catalog = catalog();
        var source = layout(catalog, "a", "b", "c");
        var target = layout(catalog, "b", "c", "d", "e");
        var plan = ArchetypeTransition.plan(source, target);
        assertEquals(source, plan.source());
        assertEquals(target, plan.target());
        assertEquals(List.of(1, 2), plan.retained());
        assertEquals(List.of(3, 4), plan.added());
        assertEquals(List.of(0), plan.removed());
        assertEquals(List.of(
                new ArchetypeTransition.ColumnTransfer(2, 1, ArenaColumnType.FLOAT),
                new ArchetypeTransition.ColumnTransfer(3, 2, ArenaColumnType.LONG)), plan.transfers());
        assertTrue(plan.changesSignature());
        assertThrows(UnsupportedOperationException.class, () -> plan.retained().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.added().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.removed().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.transfers().clear());
        var reverse = ArchetypeTransition.plan(target, source);
        assertEquals(plan.added(), reverse.removed());
        assertEquals(plan.removed(), reverse.added());
        assertEquals(List.of(
                new ArchetypeTransition.ColumnTransfer(1, 2, ArenaColumnType.FLOAT),
                new ArchetypeTransition.ColumnTransfer(2, 3, ArenaColumnType.LONG)), reverse.transfers());
    }

    @Test
    void emptyTagOnlyAndIdentityTransitionsAreValid() {
        var catalog = catalog();
        var empty = layout(catalog);
        var tags = layout(catalog, "c", "e");
        var populated = layout(catalog, "a", "b", "c", "d", "e");
        var add = ArchetypeTransition.plan(empty, tags);
        assertEquals(List.of(2, 4), add.added());
        assertTrue(add.retained().isEmpty());
        assertTrue(add.removed().isEmpty());
        assertTrue(add.transfers().isEmpty());
        assertTrue(add.changesSignature());
        var drop = ArchetypeTransition.plan(tags, empty);
        assertEquals(List.of(2, 4), drop.removed());
        assertTrue(drop.transfers().isEmpty());
        var same = ArchetypeTransition.plan(populated, layout(catalog, "e", "d", "c", "b", "a"));
        assertFalse(same.changesSignature());
        assertEquals(List.of(0, 1, 2, 3, 4), same.retained());
        assertTrue(same.added().isEmpty());
        assertTrue(same.removed().isEmpty());
        assertEquals(List.of(
                new ArchetypeTransition.ColumnTransfer(1, 1, ArenaColumnType.BYTE),
                new ArchetypeTransition.ColumnTransfer(2, 2, ArenaColumnType.FLOAT),
                new ArchetypeTransition.ColumnTransfer(3, 3, ArenaColumnType.LONG),
                new ArchetypeTransition.ColumnTransfer(4, 4, ArenaColumnType.DOUBLE)), same.transfers());
        assertFalse(ArchetypeTransition.plan(empty, empty).changesSignature());
    }

    @Test
    void foreignCatalogsAndNullLayoutsRejectBeforePlanning() {
        var source = layout(catalog(), "b");
        assertThrows(IllegalArgumentException.class,
                () -> ArchetypeTransition.plan(source, layout(catalog(), "b")));
        assertThrows(NullPointerException.class, () -> ArchetypeTransition.plan(null, source));
        assertThrows(NullPointerException.class, () -> ArchetypeTransition.plan(source, null));
    }
}
