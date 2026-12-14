package io.github.f000nkkk.livingrealms.platform.minecraft.ui.citizen;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFamilySnapshot;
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
                var menu = CitizenProfileDialog.create(some(new CitizenProfileDialog.Appearance(stage, sex)), none());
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
                assertEquals(3, common.body().size());
                assertLine((PlainMessage) common.body().get(0), "age", "stage." + stage.name().toLowerCase(java.util.Locale.ROOT));
                assertLine((PlainMessage) common.body().get(1), "sex", "sex." + sex.name().toLowerCase(java.util.Locale.ROOT));
            }
        }
    }

    @Test
    void doesNotInventDetailsBeforeAppearanceIsKnown() {
        var menu = CitizenProfileDialog.create(none(), none());
        assertEquals(2, menu.common().body().size());
        var message = assertInstanceOf(PlainMessage.class, menu.common().body().getFirst());
        assertEquals("gui.livingrealms.citizen.profile_unavailable", translated(message.contents()).getKey());
    }

    @Test
    void familyRowsCanBeIsolatedInTheirTabAndNeverInventAParent() {
        var parent = java.util.UUID.fromString("12345678-0000-0000-0000-000000000001");
        var child = java.util.UUID.fromString("87654321-0000-0000-0000-000000000001");
        var family = new CitizenFamilySnapshot(CitizenFamilySnapshot.Parentage.RECORDED, some(parent), none(),
                2, java.util.List.of(child));
        var lines = CitizenProfileDialog.create(none(), some(family)).common().body().stream()
                .map(PlainMessage.class::cast).map(PlainMessage::contents)
                .map(CitizenProfileDialogTest::translated).toList();
        assertEquals(java.util.List.of("profile_unavailable", "family.mother", "family.father",
                "family.children_known", "family.child").stream().map(key -> CitizenProfileDialog.KEY + key).toList(),
                lines.stream().map(TranslatableContents::getKey).toList());
        assertEquals("12345678", ((Component) lines.get(1).getArgs()[0]).getString());
        assertEquals(CitizenProfileDialog.KEY + "family.relative_unavailable",
                translated((Component) lines.get(2).getArgs()[0]).getKey());
        assertEquals(2, lines.get(3).getArgs()[0]);
        assertEquals("87654321", ((Component) lines.get(4).getArgs()[0]).getString());
    }

    @Test
    void displaysNutritionOnlyForAuthorizedKnownRations() {
        var family = new CitizenFamilySnapshot(CitizenFamilySnapshot.Parentage.UNRECORDED, none(), none(),
                0, java.util.List.of());
        for (int units = 0; units <= 3; units++) {
            var body = CitizenProfileDialog.create(none(), some(family), units, -1).common().body();
            var ration = translated(((PlainMessage) body.get(body.size() - 2)).contents());
            assertEquals(CitizenProfileDialog.KEY + "nutrition.ration", ration.getKey());
            assertEquals(units, ration.getArgs()[0]);
            assertEquals(3, ration.getArgs()[1]);
            assertEquals(CitizenProfileDialog.KEY + (units == 3 ? "nutrition.fed" : units == 0
                    ? "nutrition.hungry" : "nutrition.partial"),
                    translated(((PlainMessage) body.getLast()).contents()).getKey());
        }
        assertEquals(2, CitizenProfileDialog.create(none(), none(), 0, 12).common().body().size());
        assertEquals(CitizenProfileDialog.create(none(), some(family)).common().body(),
                CitizenProfileDialog.create(none(), some(family), -1, -1).common().body());
    }

    @Test
    void displaysPersistentDebtSeparatelyFromCurrentRationAndRecovery() {
        var family = new CitizenFamilySnapshot(CitizenFamilySnapshot.Parentage.UNRECORDED, none(), none(),
                0, java.util.List.of());
        var recovering = CitizenProfileDialog.create(none(), some(family), 3, 9).common().body();
        var deficit = translated(((PlainMessage) recovering.get(recovering.size() - 2)).contents());
        assertEquals(CitizenProfileDialog.KEY + "nutrition.debt", deficit.getKey());
        assertEquals(9, deficit.getArgs()[0]);
        assertEquals(12, deficit.getArgs()[1]);
        assertEquals(CitizenProfileDialog.KEY + "nutrition.recovering",
                translated(((PlainMessage) recovering.getLast()).contents()).getKey());
        var unknown = CitizenProfileDialog.create(none(), some(family), -1, 9).common().body();
        assertEquals(CitizenProfileDialog.KEY + "nutrition.ration_unknown",
                translated(((PlainMessage) unknown.getLast()).contents()).getKey());
        var full = CitizenProfileDialog.create(none(), some(family), 3, 0).common().body();
        assertEquals(CitizenProfileDialog.KEY + "nutrition.debt",
                translated(((PlainMessage) full.getLast()).contents()).getKey());
        assertEquals(CitizenProfileDialog.create(none(), some(family)).common().body(),
                CitizenProfileDialog.create(none(), some(family), 4, 13).common().body());
        assertEquals(2, CitizenProfileDialog.create(none(), none(), 3, 9).common().body().size());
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
