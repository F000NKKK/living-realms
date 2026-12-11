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

final class RealmLayerVisibilityTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "infrastructure");
    private static final NamespacedId HOME = new NamespacedId("livingrealms", "functional");
    private static final NamespacedId UNKNOWN = new NamespacedId("test", "unknown");
    private static final Set<NamespacedId> LAYERS = Set.of(ROAD, HOME);

    @Test
    void defaultsFrozenCatalogAndIsolation() {
        var input = new HashSet<>(LAYERS);
        var state = new RealmLayerVisibility(2, input);
        input.clear();
        input.add(UNKNOWN);
        assertEquals(LAYERS, state.catalog());
        assertThrows(UnsupportedOperationException.class, () -> state.catalog().clear());
        assertTrue(state.visible(FIRST, ROAD));
        assertFalse(state.visible(FIRST, UNKNOWN));
        assertFalse(state.set(FIRST, UNKNOWN, false));
        assertTrue(state.set(FIRST, ROAD, false));
        assertTrue(state.set(FIRST, ROAD, false));
        assertFalse(state.visible(FIRST, ROAD));
        assertTrue(state.visible(FIRST, HOME));
        assertTrue(state.visible(SECOND, ROAD));
        assertTrue(state.set(FIRST, HOME, false));
        assertTrue(state.set(FIRST, ROAD, true));
        assertFalse(state.visible(FIRST, HOME));
        assertTrue(state.visible(FIRST, ROAD));
    }

    @Test
    void boundsOverridesAndReleasesLastHiddenLayer() {
        var state = new RealmLayerVisibility(1, LAYERS);
        assertTrue(state.set(FIRST, ROAD, false));
        assertFalse(state.set(SECOND, HOME, false));
        assertTrue(state.visible(SECOND, HOME));
        assertTrue(state.set(SECOND, HOME, true));
        assertTrue(state.set(FIRST, HOME, false));
        assertTrue(state.set(FIRST, ROAD, true));
        assertFalse(state.set(SECOND, HOME, false));
        assertTrue(state.set(FIRST, HOME, true));
        assertTrue(state.set(SECOND, HOME, false));
        assertFalse(state.visible(SECOND, HOME));
        state.reset(SECOND);
        assertTrue(state.visible(SECOND, HOME));
        assertTrue(state.set(FIRST, ROAD, false));
    }

    @Test
    void prunesOnlyDisconnectedPlayers() {
        var state = new RealmLayerVisibility(2, LAYERS);
        assertTrue(state.set(FIRST, ROAD, false));
        assertTrue(state.set(SECOND, HOME, false));
        state.retain(FIRST::equals);
        assertFalse(state.visible(FIRST, ROAD));
        assertTrue(state.visible(SECOND, HOME));
        state.retain(player -> false);
        assertTrue(state.visible(FIRST, ROAD));
    }

    @Test
    void rejectsInvalidArgumentsAndForeignThreads() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new RealmLayerVisibility(0, LAYERS));
        assertThrows(IllegalArgumentException.class, () -> new RealmLayerVisibility(-1, LAYERS));
        assertThrows(NullPointerException.class, () -> new RealmLayerVisibility(1, null));
        var state = new RealmLayerVisibility(1, LAYERS);
        assertTrue(state.set(FIRST, ROAD, false));
        assertThrows(NullPointerException.class, () -> state.visible(null, ROAD));
        assertThrows(NullPointerException.class, () -> state.visible(FIRST, null));
        assertThrows(NullPointerException.class, () -> state.set(null, ROAD, true));
        assertThrows(NullPointerException.class, () -> state.set(FIRST, null, true));
        assertThrows(NullPointerException.class, () -> state.reset(null));
        assertThrows(NullPointerException.class, () -> state.retain(null));
        assertWrongThread(() -> state.visible(FIRST, ROAD));
        assertWrongThread(() -> state.set(FIRST, ROAD, true));
        assertWrongThread(() -> state.reset(FIRST));
        assertWrongThread(() -> state.retain(player -> false));
        assertFalse(state.visible(FIRST, ROAD));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var failure = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, failure.getCause());
    }
}
