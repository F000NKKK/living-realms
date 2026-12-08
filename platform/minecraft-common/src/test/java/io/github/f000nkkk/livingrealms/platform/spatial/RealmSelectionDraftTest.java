package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmSelectionDraftTest {

    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ELSEWHERE = new NamespacedId("test", "elsewhere");
    private static final BlockPoint LOW = new BlockPoint(-2, 0, -2);
    private static final BlockPoint HIGH = new BlockPoint(2, 4, 2);
    private static final BlockPoint MOVED = new BlockPoint(5, 6, 5);
    private static final BlockPoint SECOND = new BlockPoint(7, 8, 7);
    private static final Cuboid ORIGINAL = Cuboid.between(LOW, HIGH);

    @Test
    void repeatedFirstClickPreservesSecondCornerUntilExplicitClearOrDimensionChange() {
        var selection = new RealmSelection(1);
        assertTrue(selection.first(OWNER, WORLD, LOW));
        assertTrue(selection.first(OWNER, WORLD, MOVED));
        assertTrue(selection.bounds(OWNER, WORLD).isNone());
        assertTrue(selection.second(OWNER, WORLD, HIGH));
        assertTrue(selection.first(OWNER, WORLD, LOW));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(ORIGINAL::equals));
        assertTrue(selection.first(OWNER, WORLD, MOVED));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(Cuboid.between(MOVED, HIGH)::equals));
        assertTrue(selection.second(OWNER, WORLD, SECOND));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(Cuboid.between(MOVED, SECOND)::equals));
        assertTrue(selection.first(OWNER, ELSEWHERE, LOW));
        assertTrue(selection.bounds(OWNER, ELSEWHERE).isNone());
        assertTrue(selection.preview(OWNER, ELSEWHERE).isSomeAnd(Cuboid.between(LOW, LOW)::equals));
        assertTrue(selection.second(OWNER, ELSEWHERE, HIGH));
        selection.clear(OWNER);
        assertTrue(selection.first(OWNER, ELSEWHERE, MOVED));
        assertTrue(selection.bounds(OWNER, ELSEWHERE).isNone());
    }

    @Test
    void initializesCompleteDraftAndPreservesLogicalOppositeCorner() {
        var selection = new RealmSelection(1);
        assertTrue(selection.replace(OWNER, WORLD, ORIGINAL));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(ORIGINAL::equals));
        assertTrue(selection.moveFirst(OWNER, WORLD, MOVED));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(Cuboid.between(MOVED, HIGH)::equals));
        assertTrue(selection.second(OWNER, WORLD, SECOND));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(Cuboid.between(MOVED, SECOND)::equals));
        assertTrue(selection.replace(OWNER, WORLD, ORIGINAL));
        assertTrue(selection.preview(OWNER, WORLD).isSomeAnd(ORIGINAL::equals));
    }

    @Test
    void rejectsCapacityMissingAndCrossDimensionWithoutCreatingDraft() {
        var selection = new RealmSelection(1);
        assertFalse(selection.moveFirst(OWNER, WORLD, MOVED));
        assertTrue(selection.replace(OWNER, WORLD, ORIGINAL));
        assertFalse(selection.replace(OTHER, WORLD, ORIGINAL));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(ORIGINAL::equals));
        assertTrue(selection.preview(OTHER, WORLD).isNone());
        assertFalse(selection.moveFirst(OWNER, ELSEWHERE, MOVED));
        assertTrue(selection.bounds(OWNER, WORLD).isNone());
        assertTrue(selection.replace(OTHER, WORLD, ORIGINAL));
        selection.clear(OTHER);
        assertTrue(selection.bounds(OTHER, WORLD).isNone());
    }

    @Test
    void numericReplacementPreservesLogicalOrderAcrossCrossedAxes() {
        var selection = new RealmSelection(1);
        assertTrue(selection.replace(OWNER, WORLD, HIGH, LOW));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(ORIGINAL::equals));
        assertFalse(selection.replace(OTHER, WORLD, LOW, HIGH));
        assertTrue(selection.moveFirst(OWNER, WORLD, MOVED));
        assertTrue(selection.bounds(OWNER, WORLD).isSomeAnd(Cuboid.between(MOVED, LOW)::equals));
        assertThrows(NullPointerException.class, () -> selection.replace(OWNER, WORLD, null, HIGH));
        assertThrows(NullPointerException.class, () -> selection.replace(OWNER, WORLD, LOW, null));
    }

    @Test
    void exposesOrientationOnlyForCompleteSelectionInItsOwnDimension() {
        var selection = new RealmSelection(1);
        assertTrue(selection.order(OWNER, WORLD) == CornerOrder.NORMAL);
        assertTrue(selection.first(OWNER, WORLD, HIGH));
        assertTrue(selection.order(OWNER, WORLD) == CornerOrder.NORMAL);
        assertTrue(selection.second(OWNER, WORLD, LOW));
        assertTrue(selection.order(OWNER, WORLD) == CornerOrder.XYZ);
        assertTrue(selection.moveFirst(OWNER, WORLD, new BlockPoint(-5, 6, -5)));
        assertTrue(selection.order(OWNER, WORLD) == CornerOrder.Y);
        assertTrue(selection.order(OWNER, ELSEWHERE) == CornerOrder.NORMAL);
        assertTrue(selection.preview(OWNER, WORLD).isNone());
    }

    @Test
    void handlesIncompleteSelectionAndRejectsNullInput() {
        var selection = new RealmSelection(1);
        assertTrue(selection.first(OWNER, WORLD, LOW));
        assertTrue(selection.moveFirst(OWNER, WORLD, MOVED));
        assertTrue(selection.bounds(OWNER, WORLD).isNone());
        assertTrue(selection.preview(OWNER, WORLD).isSomeAnd(Cuboid.between(MOVED, MOVED)::equals));
        assertThrows(NullPointerException.class, () -> selection.replace(OWNER, WORLD, null));
        assertThrows(NullPointerException.class, () -> selection.moveFirst(OWNER, WORLD, null));
    }
}
