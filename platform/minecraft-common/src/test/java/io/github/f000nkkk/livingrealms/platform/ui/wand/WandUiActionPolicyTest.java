package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTargets;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode.CREATE;
import static io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode.EDIT;
import static io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode.VIEW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WandUiActionPolicyTest {

    private static final UUID ZONE = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final Revision REVISION = new Revision(3);

    @Test
    void checksEveryActionAgainstEveryMode() {
        for (var mode : RealmWandMode.values()) {
            assertTrue(WandUiActionPolicy.allows(mode, WandUiAction.Simple.OPEN));
            assertFalse(WandUiActionPolicy.allows(mode, WandUiAction.Simple.CLOSE));
            assertFalse(WandUiActionPolicy.allows(mode, WandUiAction.Simple.HELLO));
            assertFalse(WandUiActionPolicy.allows(mode, WandUiAction.Simple.RECOVER));
            assertFalse(WandUiActionPolicy.allows(mode, WandUiAction.Simple.HUD_OPEN));
            assertFalse(WandUiActionPolicy.allows(mode, WandUiAction.Simple.ADVANCED_OPEN));
            assertTrue(WandUiActionPolicy.allows(mode, WandUiAction.Simple.RESET_LAYERS));
            assertEquals(mode == CREATE, WandUiActionPolicy.allows(mode, WandUiAction.Simple.CREATE));
            assertEquals(mode == CREATE, WandUiActionPolicy.allows(mode, WandUiAction.Simple.CLEAR_SELECTION));
            assertEquals(mode != CREATE, WandUiActionPolicy.allows(mode, WandUiAction.Simple.CLEAR_TARGET));
            assertTrue(WandUiActionPolicy.allows(mode, new WandUiAction.Mode(EDIT)));
            assertTrue(WandUiActionPolicy.allows(mode, new WandUiAction.Layer(WORLD, true)));
            var point = new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(0, 0, 0);
            assertEquals(mode != VIEW, WandUiActionPolicy.allows(mode, new WandUiAction.Coordinates(point, point)));
            assertEquals(mode == CREATE, WandUiActionPolicy.allows(mode, new WandUiAction.Type(WORLD, false)));
            assertEquals(mode == EDIT, WandUiActionPolicy.allows(mode, new WandUiAction.Type(WORLD, true)));
            for (var operation : WandUiAction.Operation.values()) {
                boolean allowed = switch (operation) {
                    case INSPECT -> mode != CREATE;
                    case BEGIN_EDIT, CANCEL_EDIT, CONFIRM_EDIT -> mode == EDIT;
                    case REFRESH, REQUEST_DELETE, DELETE, CAPTURE_SAMPLE -> mode == VIEW;
                };
                assertEquals(allowed, WandUiActionPolicy.allows(mode,
                        new WandUiAction.Target(operation, ZONE, REVISION)));
            }
        }
    }

    @Test
    void matchesOnlyExactTargetAndRevision() {
        var current = new RealmZoneTargets.Target(ZONE, WORLD, REVISION);
        var action = new WandUiAction.Target(WandUiAction.Operation.CONFIRM_EDIT, ZONE, REVISION);
        assertTrue(WandUiActionPolicy.matches(current, action));
        assertFalse(WandUiActionPolicy.matches(current,
                new WandUiAction.Target(action.operation(), OTHER, REVISION)));
        assertFalse(WandUiActionPolicy.matches(current,
                new WandUiAction.Target(action.operation(), ZONE, Revision.INITIAL)));
        assertThrows(NullPointerException.class, () -> WandUiActionPolicy.matches(null, action));
        assertThrows(NullPointerException.class, () -> WandUiActionPolicy.matches(current, null));
        assertThrows(NullPointerException.class, () -> WandUiActionPolicy.allows(null, action));
        assertThrows(NullPointerException.class, () -> WandUiActionPolicy.allows(EDIT, null));
    }
}
