package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmZoneTypesTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "roadway");
    private static final NamespacedId CURB = new NamespacedId("livingrealms", "curb");
    private static final NamespacedId WALK = new NamespacedId("livingrealms", "sidewalk");
    private static final NamespacedId UNKNOWN = new NamespacedId("other", "unknown");
    private static final Set<NamespacedId> TYPES = Set.of(ROAD, CURB, WALK);

    @Test
    void defaultsFrozenCatalogAndIsolation() {
        var catalog = new HashSet<>(TYPES);
        var types = new RealmZoneTypes(2, catalog, ROAD);
        catalog.clear();
        catalog.add(UNKNOWN);
        assertEquals(ROAD, types.get(FIRST));
        assertTrue(types.set(FIRST, CURB));
        assertFalse(types.set(FIRST, UNKNOWN));
        assertEquals(CURB, types.get(FIRST));
        assertEquals(ROAD, types.get(SECOND));
        assertTrue(types.set(SECOND, WALK));
        assertEquals(WALK, types.get(SECOND));
    }

    @Test
    void capacityAndDefaultRelease() {
        var types = new RealmZoneTypes(1, TYPES, ROAD);
        assertTrue(types.set(FIRST, CURB));
        assertFalse(types.set(SECOND, WALK));
        assertEquals(ROAD, types.get(SECOND));
        assertTrue(types.set(FIRST, WALK));
        assertEquals(WALK, types.get(FIRST));
        assertTrue(types.set(SECOND, ROAD));
        assertTrue(types.set(FIRST, ROAD));
        assertEquals(ROAD, types.get(FIRST));
        assertTrue(types.set(SECOND, CURB));
        assertEquals(CURB, types.get(SECOND));
    }

    @Test
    void pruneOnlyDisconnectedPlayers() {
        var types = new RealmZoneTypes(2, TYPES, ROAD);
        assertTrue(types.set(FIRST, CURB));
        assertTrue(types.set(SECOND, WALK));
        types.retain(FIRST::equals);
        assertEquals(CURB, types.get(FIRST));
        assertEquals(ROAD, types.get(SECOND));
        types.retain(player -> false);
        assertEquals(ROAD, types.get(FIRST));
    }

    @Test
    void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> new RealmZoneTypes(0, TYPES, ROAD));
        assertThrows(IllegalArgumentException.class, () -> new RealmZoneTypes(-1, TYPES, ROAD));
        assertThrows(IllegalArgumentException.class, () -> new RealmZoneTypes(1, TYPES, UNKNOWN));
        assertThrows(NullPointerException.class, () -> new RealmZoneTypes(1, TYPES, null));
        assertThrows(NullPointerException.class, () -> new RealmZoneTypes(1, null, ROAD));
        var types = new RealmZoneTypes(1, TYPES, ROAD);
        assertTrue(types.set(FIRST, CURB));
        assertThrows(NullPointerException.class, () -> types.get(null));
        assertThrows(NullPointerException.class, () -> types.set(null, ROAD));
        assertThrows(NullPointerException.class, () -> types.set(FIRST, null));
        assertThrows(NullPointerException.class, () -> types.retain(null));
        assertEquals(CURB, types.get(FIRST));
    }

    @Test
    void rejectsCrossThreadAccess() throws InterruptedException {
        var types = new RealmZoneTypes(1, TYPES, ROAD);
        assertTrue(types.set(FIRST, CURB));
        assertWrongThread(() -> types.get(FIRST));
        assertWrongThread(() -> types.set(FIRST, ROAD));
        assertWrongThread(() -> types.retain(player -> false));
        assertEquals(CURB, types.get(FIRST));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var failure = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, failure.getCause());
    }
}
