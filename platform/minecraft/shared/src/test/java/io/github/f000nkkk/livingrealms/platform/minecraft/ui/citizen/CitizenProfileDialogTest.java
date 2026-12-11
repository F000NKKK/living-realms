package io.github.f000nkkk.livingrealms.platform.minecraft.ui.citizen;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenProfileDialogTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void displaysOnlyTheKnownSnapshotWithNoInteractivePayload() {
        for (var stage : CitizenLifeProfile.Stage.values()) {
            for (var sex : CitizenLifeProfile.Sex.values()) {
                var menu = CitizenProfileDialog.create(some(new CitizenProfileDialog.Appearance(stage, sex)));
                var common = menu.common();
                assertEquals("gui.livingrealms.citizen.title", translated(common.title()).getKey());
                assertTrue(common.canCloseWithEscape());
                assertFalse(common.pause());
                assertEquals(DialogAction.CLOSE, common.afterAction());
                assertTrue(common.inputs().isEmpty());
                assertEquals(1, menu.columns());
                assertEquals(1, menu.actions().size());
                assertTrue(menu.actions().getFirst().action().isEmpty());
                assertTrue(menu.exitAction().isEmpty());
                assertEquals(2, common.body().size());
                assertLine((PlainMessage) common.body().get(0), "age", "stage." + stage.name().toLowerCase(java.util.Locale.ROOT));
                assertLine((PlainMessage) common.body().get(1), "sex", "sex." + sex.name().toLowerCase(java.util.Locale.ROOT));
            }
        }
    }

    @Test
    void doesNotInventDetailsBeforeAppearanceIsKnown() {
        var menu = CitizenProfileDialog.create(none());
        assertEquals(1, menu.common().body().size());
        var message = assertInstanceOf(PlainMessage.class, menu.common().body().getFirst());
        assertEquals("gui.livingrealms.citizen.profile_unavailable", translated(message.contents()).getKey());
    }

    private static void assertLine(PlainMessage message, String line, String value) {
        var contents = translated(message.contents());
        assertEquals(CitizenProfileDialog.KEY + line, contents.getKey());
        var argument = assertInstanceOf(Component.class, contents.getArgs()[0]);
        assertEquals(CitizenProfileDialog.KEY + value, translated(argument).getKey());
    }

    private static TranslatableContents translated(Component text) {
        return assertInstanceOf(TranslatableContents.class, text.getContents());
    }
}
