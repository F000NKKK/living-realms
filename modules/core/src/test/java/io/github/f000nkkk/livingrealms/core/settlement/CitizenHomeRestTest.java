package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.HashSet;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenHomeRestTest {
    @Test
    void eveningWindowRepeatsAndLeavesMorningAvailable() {
        assertFalse(CitizenHomeRest.night(-1));
        assertFalse(CitizenHomeRest.night(12999));
        assertTrue(CitizenHomeRest.night(13000));
        assertTrue(CitizenHomeRest.night(22999));
        assertFalse(CitizenHomeRest.night(23000));
        assertTrue(CitizenHomeRest.night(37000));
        assertFalse(CitizenHomeRest.night(47000));
    }

    @Test
    void homeGoalsStayInsideLocalLevelWalkingWindow() {
        var inside = new Cuboid(new BlockPoint(3, 64, 0), new BlockPoint(5, 64, 2));
        var goals = CitizenHomeRest.goals(inside, new BlockPoint(0, 64, 0));
        assertEquals(6, goals.size());
        assertEquals(goals.size(), new HashSet<>(goals).size());
        assertEquals(new BlockPoint(3, 64, 0), goals.getFirst());
        assertTrue(goals.stream().allMatch(inside::contains));
        assertTrue(CitizenHomeRest.goals(inside, new BlockPoint(0, 63, 0)).isEmpty());
        assertTrue(CitizenHomeRest.goals(inside, new BlockPoint(-2, 64, 0)).isEmpty());
        assertTrue(CitizenHomeRest.goals(new Cuboid(new BlockPoint(0, 64, 0),
                new BlockPoint(3, 64, 3)), new BlockPoint(0, 64, 0)).isEmpty());
        assertTrue(CitizenHomeRest.goals(new Cuboid(new BlockPoint(0, 64, 0),
                new BlockPoint(1, 65, 1)), new BlockPoint(0, 64, 0)).isEmpty());
        assertThrows(UnsupportedOperationException.class, goals::clear);
        var edge = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 2, 64, 0),
                new BlockPoint(Integer.MAX_VALUE, 64, 2));
        assertEquals(9, CitizenHomeRest.goals(edge, new BlockPoint(Integer.MAX_VALUE, 64, 0)).size());
        assertTrue(CitizenHomeRest.goals(edge, new BlockPoint(Integer.MIN_VALUE, 64, 0)).isEmpty());
    }

    private static CitizenPosition.State row(java.util.UUID settlement, java.util.UUID id, CitizenLineage lineage) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, settlement),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                lineage == null ? io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()
                        : io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(lineage));
    }

    @Test
    void knownFamilyIncludesParentsChildrenSiblingsAndCoParents() {
        var home = new java.util.UUID(0, 1);
        var other = new java.util.UUID(0, 2);
        var mother = new java.util.UUID(0, 3);
        var father = new java.util.UUID(0, 4);
        var child = new java.util.UUID(0, 5);
        var sibling = new java.util.UUID(0, 6);
        var stranger = new java.util.UUID(0, 7);
        var partner = new java.util.UUID(0, 8);
        var grandchild = new java.util.UUID(0, 9);
        var foreignSibling = new java.util.UUID(0, 10);
        var rows = java.util.List.of(row(home, mother, new CitizenLineage.Founder()),
                row(home, father, null), row(home, child, new CitizenLineage.Parents(mother, father)),
                row(home, sibling, new CitizenLineage.Parents(mother, stranger)),
                row(home, stranger, null), row(home, partner, null),
                row(home, grandchild, new CitizenLineage.Parents(child, partner)),
                row(other, foreignSibling, new CitizenLineage.Parents(mother, father)));
        assertEquals(java.util.Set.of(mother, father, sibling, partner, grandchild),
                CitizenHomeRest.family(home, child, rows));
        assertEquals(java.util.Set.of(child, sibling, father, stranger), CitizenHomeRest.family(home, mother, rows));
        assertEquals(java.util.Set.of(grandchild, child), CitizenHomeRest.family(home, partner, rows));
        assertTrue(CitizenHomeRest.family(home, foreignSibling, rows).isEmpty());
        assertTrue(CitizenHomeRest.family(home, new java.util.UUID(0, 11), rows).isEmpty());
    }

    @Test
    void bedsAreCapacityNotExtraStandingSpaces() {
        assertTrue(CitizenHomeRest.hasRoom(2, 0));
        assertTrue(CitizenHomeRest.hasRoom(2, 1));
        assertFalse(CitizenHomeRest.hasRoom(2, 2));
        assertFalse(CitizenHomeRest.hasRoom(0, 0));
        assertFalse(CitizenHomeRest.hasRoom(2, 3));
        assertThrows(IllegalArgumentException.class, () -> CitizenHomeRest.hasRoom(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenHomeRest.hasRoom(1, -1));
    }
}
