package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class SurveyViewControlsTest {

    private static final UUID ID = new UUID(0, 1);

    private static ClientSurveyDownload.Context context() {
        return new ClientSurveyDownload.Context(new Object(), new Object(), ID,
                new RealmZoneTargets.Target(ID, new NamespacedId("test", "world"), new Revision(1)));
    }

    @Test
    void toggleOnlyInEligibleContextAndPreferenceSurvivesTeardown() {
        var controls = new SurveyViewControls();
        var current = some(context());
        assertTrue(controls.enabled());
        assertFalse(controls.toggle(none()));
        assertTrue(controls.enabled());
        assertTrue(controls.requestRefresh(current));
        assertTrue(controls.toggle(current));
        assertFalse(controls.enabled());
        assertFalse(controls.requestRefresh(current));
        assertFalse(controls.consumeRefresh(current));
        controls.clearIntent();
        assertFalse(controls.enabled());
        assertTrue(controls.toggle(current));
        assertTrue(controls.enabled());
        assertFalse(controls.consumeRefresh(current));
    }

    @Test
    void reloadCoalescesConsumesOnceAndCannotCrossContext() {
        var controls = new SurveyViewControls();
        var current = some(context());
        assertFalse(controls.requestRefresh(none()));
        assertFalse(controls.consumeRefresh(current));
        assertTrue(controls.requestRefresh(current));
        assertTrue(controls.requestRefresh(current));
        assertTrue(controls.consumeRefresh(current));
        assertFalse(controls.consumeRefresh(current));
        assertTrue(controls.requestRefresh(current));
        assertFalse(controls.consumeRefresh(some(context())));
        assertFalse(controls.consumeRefresh(current));
        assertTrue(controls.requestRefresh(current));
        assertFalse(controls.consumeRefresh(none()));
        assertFalse(controls.consumeRefresh(current));
        assertTrue(controls.requestRefresh(current));
        controls.clearIntent();
        assertFalse(controls.consumeRefresh(current));
        assertThrows(NullPointerException.class, () -> controls.toggle(null));
        assertThrows(NullPointerException.class, () -> controls.requestRefresh(null));
        assertThrows(NullPointerException.class, () -> controls.consumeRefresh(null));
    }
}
