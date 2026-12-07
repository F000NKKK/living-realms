package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTargets;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WandDeleteConfirmationTest {

    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final UUID ZONE = new UUID(0, 3);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final RealmZoneTargets.Target TARGET = new RealmZoneTargets.Target(ZONE, WORLD, new Revision(5));
    private static final RealmZoneTargets.Target CHANGED = new RealmZoneTargets.Target(ZONE, WORLD, new Revision(6));
    private static final int SCOPE = 17;
    private static final int NEW_SCOPE = 18;

    @Test
    void requiresExactScopeTargetAndConsumesOnce() {
        var gate = new WandDeleteConfirmation<Integer>(1, 10);
        assertFalse(gate.consume(PLAYER, SCOPE, TARGET, 0));
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 0));
        assertFalse(gate.arm(OTHER, SCOPE, TARGET, 0));
        assertFalse(gate.active(PLAYER, NEW_SCOPE, some(TARGET), 0));
        assertTrue(gate.active(PLAYER, SCOPE, some(TARGET), 9));
        assertFalse(gate.consume(OTHER, SCOPE, TARGET, 9));
        assertTrue(gate.consume(PLAYER, SCOPE, TARGET, 9));
        assertFalse(gate.consume(PLAYER, SCOPE, TARGET, 9));
        assertTrue(gate.arm(OTHER, SCOPE, TARGET, 9));
    }

    @Test
    void invalidatesExpiryChangesAndCancellationWithoutResurrection() {
        var gate = new WandDeleteConfirmation<Integer>(1, 10);
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 10));
        assertFalse(gate.active(PLAYER, SCOPE, some(TARGET), 9));
        assertFalse(gate.active(PLAYER, SCOPE, some(TARGET), 10));
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 10));
        assertTrue(gate.active(PLAYER, SCOPE, some(TARGET), 19));
        assertFalse(gate.active(PLAYER, SCOPE, some(TARGET), 20));
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 20));
        assertFalse(gate.consume(PLAYER, SCOPE, CHANGED, 20));
        assertFalse(gate.consume(PLAYER, SCOPE, TARGET, 20));
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 20));
        assertFalse(gate.active(PLAYER, SCOPE, none(), 20));
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 20));
        gate.cancel(PLAYER);
        assertFalse(gate.active(PLAYER, SCOPE, some(TARGET), 20));
    }

    @Test
    void replacementAndRetentionAreScopeBound() {
        var gate = new WandDeleteConfirmation<Integer>(2, 10);
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 0));
        assertTrue(gate.arm(PLAYER, NEW_SCOPE, CHANGED, 1));
        assertTrue(gate.arm(OTHER, SCOPE, TARGET, 1));
        assertFalse(gate.consume(PLAYER, SCOPE, TARGET, 1));
        gate.retain(1, (id, scope) -> id.equals(PLAYER) && scope == NEW_SCOPE);
        assertFalse(gate.active(OTHER, SCOPE, some(TARGET), 1));
        assertTrue(gate.consume(PLAYER, NEW_SCOPE, CHANGED, 1));
    }

    @Test
    void proactivelyExpiresUnusedConfirmationsAndPreservesFreshOnes() {
        var gate = new WandDeleteConfirmation<Integer>(2, 10);
        assertTrue(gate.arm(PLAYER, SCOPE, TARGET, 0));
        assertTrue(gate.arm(OTHER, SCOPE, TARGET, 1));
        gate.retain(9, (id, scope) -> true);
        gate.retain(10, (id, scope) -> true);
        assertFalse(gate.active(PLAYER, SCOPE, some(TARGET), 10));
        assertTrue(gate.active(OTHER, SCOPE, some(TARGET), 10));
        assertTrue(gate.arm(PLAYER, NEW_SCOPE, CHANGED, 10));
        gate.retain(9, (id, scope) -> true);
        assertFalse(gate.active(PLAYER, NEW_SCOPE, some(CHANGED), 10));
        assertTrue(gate.consume(OTHER, SCOPE, TARGET, 10));
    }

    @Test
    void validatesLimitsArgumentsAndOwnerThread() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new WandDeleteConfirmation<Integer>(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new WandDeleteConfirmation<Integer>(1, 0));
        var gate = new WandDeleteConfirmation<Integer>(1, 10);
        assertThrows(IllegalArgumentException.class, () -> gate.arm(PLAYER, SCOPE, TARGET, -1));
        assertThrows(IllegalArgumentException.class, () -> gate.active(PLAYER, SCOPE, some(TARGET), -1));
        assertThrows(NullPointerException.class, () -> gate.arm(null, SCOPE, TARGET, 0));
        assertThrows(NullPointerException.class, () -> gate.arm(PLAYER, null, TARGET, 0));
        assertThrows(NullPointerException.class, () -> gate.arm(PLAYER, SCOPE, null, 0));
        assertThrows(NullPointerException.class, () -> gate.active(null, SCOPE, some(TARGET), 0));
        assertThrows(NullPointerException.class, () -> gate.active(PLAYER, null, some(TARGET), 0));
        assertThrows(NullPointerException.class, () -> gate.active(PLAYER, SCOPE, null, 0));
        assertThrows(NullPointerException.class, () -> gate.consume(PLAYER, SCOPE, null, 0));
        assertThrows(NullPointerException.class, () -> gate.cancel(null));
        assertThrows(NullPointerException.class, () -> gate.retain(0, null));
        assertThrows(IllegalArgumentException.class, () -> gate.retain(-1, (id, scope) -> true));
        try (var executor = Executors.newSingleThreadExecutor()) {
            var failure = assertThrows(ExecutionException.class, () -> executor.submit(
                    () -> gate.arm(PLAYER, SCOPE, TARGET, 0)).get());
            assertInstanceOf(IllegalStateException.class, failure.getCause());
        }
    }
}
