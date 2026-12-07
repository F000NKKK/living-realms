package io.github.f000nkkk.livingrealms.platform.spatial;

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

final class RealmUiActionPolicyTest {

    private static final UUID ZONE = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final Revision REVISION = new Revision(3);

    @Test
    void checksEveryActionAgainstEveryMode() {
        for (var mode : RealmWandMode.values()) {
            assertTrue(RealmUiActionPolicy.allows(mode, RealmUiAction.Simple.OPEN));
            assertTrue(RealmUiActionPolicy.allows(mode, RealmUiAction.Simple.RESET_LAYERS));
            assertEquals(mode == CREATE, RealmUiActionPolicy.allows(mode, RealmUiAction.Simple.CREATE));
            assertEquals(mode == CREATE, RealmUiActionPolicy.allows(mode, RealmUiAction.Simple.CLEAR_SELECTION));
            assertEquals(mode != CREATE, RealmUiActionPolicy.allows(mode, RealmUiAction.Simple.CLEAR_TARGET));
            assertTrue(RealmUiActionPolicy.allows(mode, new RealmUiAction.Mode(EDIT)));
            assertTrue(RealmUiActionPolicy.allows(mode, new RealmUiAction.Layer(WORLD, true)));
            assertEquals(mode == CREATE, RealmUiActionPolicy.allows(mode, new RealmUiAction.Type(WORLD, false)));
            assertEquals(mode == EDIT, RealmUiActionPolicy.allows(mode, new RealmUiAction.Type(WORLD, true)));
            for (var operation : RealmUiAction.Operation.values()) {
                boolean allowed = switch (operation) {
                    case INSPECT -> mode != CREATE;
                    case BEGIN_EDIT, CANCEL_EDIT, CONFIRM_EDIT -> mode == EDIT;
                    case REFRESH -> mode == VIEW;
                    case REQUEST_DELETE, DELETE -> false;
                };
                assertEquals(allowed, RealmUiActionPolicy.allows(mode,
                        new RealmUiAction.Target(operation, ZONE, REVISION)));
            }
        }
    }

    @Test
    void matchesOnlyExactTargetAndRevision() {
        var current = new RealmZoneTargets.Target(ZONE, WORLD, REVISION);
        var action = new RealmUiAction.Target(RealmUiAction.Operation.CONFIRM_EDIT, ZONE, REVISION);
        assertTrue(RealmUiActionPolicy.matches(current, action));
        assertFalse(RealmUiActionPolicy.matches(current,
                new RealmUiAction.Target(action.operation(), OTHER, REVISION)));
        assertFalse(RealmUiActionPolicy.matches(current,
                new RealmUiAction.Target(action.operation(), ZONE, Revision.INITIAL)));
        assertThrows(NullPointerException.class, () -> RealmUiActionPolicy.matches(null, action));
        assertThrows(NullPointerException.class, () -> RealmUiActionPolicy.matches(current, null));
        assertThrows(NullPointerException.class, () -> RealmUiActionPolicy.allows(null, action));
        assertThrows(NullPointerException.class, () -> RealmUiActionPolicy.allows(EDIT, null));
    }
}
