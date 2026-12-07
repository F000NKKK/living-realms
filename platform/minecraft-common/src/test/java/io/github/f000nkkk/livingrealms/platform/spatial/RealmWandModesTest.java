package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmWandModesTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    @Test
    void defaultsAndModeCapabilities() {
        var modes = new RealmWandModes(1);
        assertEquals(RealmWandMode.CREATE, modes.get(FIRST));
        assertEquals(RealmWandMode.CREATE, modes.get(SECOND));
        assertTrue(RealmWandMode.CREATE.selectsCorners());
        assertFalse(RealmWandMode.VIEW.selectsCorners());
        assertTrue(RealmWandMode.EDIT.selectsCorners());
        assertTrue(modes.set(FIRST, RealmWandMode.VIEW));
        assertEquals(RealmWandMode.VIEW, modes.get(FIRST));
        assertEquals(RealmWandMode.CREATE, modes.get(SECOND));
    }

    @Test
    void cyclesInStableOrderAndPreservesOtherPlayers() {
        var modes = new RealmWandModes(1);
        assertTrue(modes.set(FIRST, modes.get(FIRST).next()));
        assertEquals(RealmWandMode.VIEW, modes.get(FIRST));
        assertEquals(RealmWandMode.CREATE, modes.get(SECOND));
        assertFalse(modes.set(SECOND, modes.get(SECOND).next()));
        assertTrue(modes.set(FIRST, modes.get(FIRST).next()));
        assertEquals(RealmWandMode.EDIT, modes.get(FIRST));
        assertTrue(modes.set(FIRST, modes.get(FIRST).next()));
        assertEquals(RealmWandMode.CREATE, modes.get(FIRST));
        assertTrue(modes.set(SECOND, modes.get(SECOND).next()));
        assertEquals(RealmWandMode.VIEW, modes.get(SECOND));
    }

    @Test
    void capacityAndDefaultRelease() {
        var modes = new RealmWandModes(1);
        assertTrue(modes.set(FIRST, RealmWandMode.VIEW));
        assertFalse(modes.set(SECOND, RealmWandMode.EDIT));
        assertEquals(RealmWandMode.CREATE, modes.get(SECOND));
        assertTrue(modes.set(FIRST, RealmWandMode.EDIT));
        assertEquals(RealmWandMode.EDIT, modes.get(FIRST));
        assertTrue(modes.set(SECOND, RealmWandMode.CREATE));
        assertTrue(modes.set(FIRST, RealmWandMode.CREATE));
        assertEquals(RealmWandMode.CREATE, modes.get(FIRST));
        assertTrue(modes.set(SECOND, RealmWandMode.EDIT));
        assertEquals(RealmWandMode.EDIT, modes.get(SECOND));
    }

    @Test
    void pruneOnlyDisconnectedPlayers() {
        var modes = new RealmWandModes(2);
        assertTrue(modes.set(FIRST, RealmWandMode.EDIT));
        assertTrue(modes.set(SECOND, RealmWandMode.VIEW));
        modes.retain(FIRST::equals);
        assertEquals(RealmWandMode.EDIT, modes.get(FIRST));
        assertEquals(RealmWandMode.CREATE, modes.get(SECOND));
        assertTrue(modes.set(SECOND, RealmWandMode.VIEW));
        modes.retain(player -> false);
        assertEquals(RealmWandMode.CREATE, modes.get(FIRST));
        assertEquals(RealmWandMode.CREATE, modes.get(SECOND));
    }

    @Test
    void rejectsInvalidArgumentsWithoutChangingState() {
        assertThrows(IllegalArgumentException.class, () -> new RealmWandModes(0));
        assertThrows(IllegalArgumentException.class, () -> new RealmWandModes(-1));
        var modes = new RealmWandModes(1);
        assertTrue(modes.set(FIRST, RealmWandMode.EDIT));
        assertThrows(NullPointerException.class, () -> modes.get(null));
        assertThrows(NullPointerException.class, () -> modes.set(null, RealmWandMode.CREATE));
        assertThrows(NullPointerException.class, () -> modes.set(FIRST, null));
        assertThrows(NullPointerException.class, () -> modes.retain(null));
        assertEquals(RealmWandMode.EDIT, modes.get(FIRST));
    }

    @Test
    void rejectsEveryCrossThreadEntryPoint() throws Exception {
        var modes = new RealmWandModes(1);
        assertTrue(modes.set(FIRST, RealmWandMode.EDIT));
        assertWrongThread(() -> modes.get(FIRST));
        assertWrongThread(() -> modes.set(FIRST, RealmWandMode.CREATE));
        assertWrongThread(() -> modes.retain(player -> false));
        assertEquals(RealmWandMode.EDIT, modes.get(FIRST));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        var thread = Thread.ofVirtual().start(task);
        thread.join();
        var failure = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, failure.getCause());
    }
}
