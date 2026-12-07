package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiSnapshotRecoveryTest {

    @Test
    void renewsIdleSnapshotAndPacesUnansweredRecovery() {
        var recovery = new UiSnapshotRecovery(4, 2);
        var calls = new AtomicInteger();
        for (int tick = 0; tick < 3; tick++) {
            recovery.tick(false, false, calls::incrementAndGet);
        }
        assertEquals(0, calls.get());
        recovery.tick(false, false, calls::incrementAndGet);
        assertEquals(1, calls.get());
        recovery.tick(false, true, calls::incrementAndGet);
        assertEquals(1, calls.get());
        recovery.tick(false, true, calls::incrementAndGet);
        assertEquals(2, calls.get());
        recovery.reset();
        recovery.tick(false, false, calls::incrementAndGet);
        assertEquals(2, calls.get());
        recovery.tick(false, true, calls::incrementAndGet);
        assertEquals(3, calls.get());
    }

    @Test
    void waitsForMutationAndPacesThrownRecovery() {
        var recovery = new UiSnapshotRecovery(2, 2);
        recovery.tick(false, false, () -> { throw new AssertionError(); });
        for (int tick = 0; tick < 5; tick++) {
            recovery.tick(true, true, () -> { throw new AssertionError(); });
        }
        assertThrows(IllegalStateException.class, () -> recovery.tick(false, true,
                () -> { throw new IllegalStateException(); }));
        recovery.tick(false, true, () -> { throw new AssertionError(); });
        recovery.tick(true, true, () -> { throw new AssertionError(); });
        var calls = new AtomicInteger();
        recovery.tick(false, false, calls::incrementAndGet);
        assertEquals(1, calls.get());
        recovery.tick(false, false, calls::incrementAndGet);
        assertEquals(1, calls.get());
        recovery.tick(false, false, calls::incrementAndGet);
        assertEquals(2, calls.get());
    }

    @Test
    void validatesIntervalsAndCallback() {
        assertThrows(IllegalArgumentException.class, () -> new UiSnapshotRecovery(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new UiSnapshotRecovery(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiSnapshotRecovery(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new UiSnapshotRecovery(1, -1));
        var recovery = new UiSnapshotRecovery(1, 1);
        assertThrows(NullPointerException.class, () -> recovery.tick(false, false, null));
    }
}
