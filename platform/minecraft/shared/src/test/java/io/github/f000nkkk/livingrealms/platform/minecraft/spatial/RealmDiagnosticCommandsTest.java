package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.UiStateTransport;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerDebugConfig;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class RealmDiagnosticCommandsTest {
    @Test
    void offByDefaultDoesNotBuildOrAdvertiseAnyDiagnosticGroup() {
        var root = LiteralArgumentBuilder.<Boolean>literal("realm");
        RealmDiagnosticCommands.attach(root, false, allowed -> true, unused -> fail("must not build"));
        var realm = new CommandDispatcher<Boolean>().register(root);
        assertNull(realm.getChild("diagnostics"));
        assertNull(realm.getChild("debug"));
    }

    @Test
    void onePermissionGateCoversCommandsAndSuggestions() throws CommandSyntaxException {
        var root = LiteralArgumentBuilder.<Boolean>literal("realm");
        var dispatcher = new CommandDispatcher<Boolean>();
        RealmDiagnosticCommands.attach(root, true, allowed -> allowed,
                node -> node.then(LiteralArgumentBuilder.<Boolean>literal("stock")
                        .then(LiteralArgumentBuilder.<Boolean>literal("status").executes(context -> 73))));
        var realm = dispatcher.register(root);
        assertNull(realm.getChild("stock"));
        assertNull(realm.getChild("debug"));
        assertEquals(73, dispatcher.execute("realm diagnostics stock status", true));
        assertThrows(CommandSyntaxException.class,
                () -> dispatcher.execute("realm diagnostics stock status", false));
        var diagnostics = realm.getChild("diagnostics");
        assertFalse(diagnostics.canUse(false));
        assertTrue(diagnostics.canUse(true));
        assertFalse(dispatcher.getSmartUsage(realm, false).containsKey(diagnostics));
        assertTrue(dispatcher.getSmartUsage(realm, true).containsKey(diagnostics));
    }
    @Test
    void nativeRegistrationKeepsGameplayAndRetiresFlatCommandsEvenWhenEnabled() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (boolean enabled : new boolean[]{false, true}) {
            var dispatcher = new CommandDispatcher<CommandSourceStack>();
            new MinecraftRealmZones((player, frame) -> false, UiStateTransport.disabled(),
                    new ServerDebugConfig(enabled, false)).register(dispatcher);
            var realm = dispatcher.getRoot().getChild("realm");
            assertNotNull(realm.getChild("settlement_preview_shelter"));
            for (var legacy : java.util.List.of("settlement_found", "settlement_route", "settlement_walk",
                    "settlement_supply_register", "rail_survey", "debug")) {
                assertNull(realm.getChild(legacy), legacy);
            }
            var diagnostics = realm.getChild("diagnostics");
            if (enabled) {
                for (var group : java.util.List.of("settlement", "navigation", "stock", "rail")) {
                    assertNotNull(diagnostics.getChild(group), group);
                }
                assertNotNull(diagnostics.getChild("navigation").getChild("experimental"));
            } else {
                assertNull(diagnostics);
            }
        }
    }

}
