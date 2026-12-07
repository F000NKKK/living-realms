package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Locale;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** Transitional, authenticated command interface for the wand mode selector. */
final class RealmModeCommands {

    private static final String MODE_KEY = "mode.livingrealms.realm.";
    private static final String MESSAGE = "message.livingrealms.realm.";

    private RealmModeCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> attach(
            LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        var selector = Commands.literal("mode").executes(context -> current(context.getSource(), zones));
        for (var mode : RealmWandMode.values()) {
            selector.then(Commands.literal(mode.name().toLowerCase(Locale.ROOT))
                    .executes(context -> change(context.getSource(), zones, mode)));
        }
        return root.then(selector);
    }

    static Component label(RealmWandMode mode) {
        return Component.translatable(MODE_KEY + mode.name().toLowerCase(Locale.ROOT));
    }

    private static int current(CommandSourceStack source, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        source.sendSuccess(() -> Component.translatable(MESSAGE + "mode_current", label(zones.mode(player))), false);
        return 1;
    }

    private static int change(CommandSourceStack source, MinecraftRealmZones zones, RealmWandMode mode)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        if (!zones.setMode(player, mode)) {
            return reject(source, "mode_capacity");
        }
        source.sendSuccess(() -> Component.translatable(MESSAGE + "mode_current", label(mode)), false);
        return 1;
    }

    private static int reject(CommandSourceStack source, String suffix) {
        source.sendFailure(Component.translatable(MESSAGE + suffix));
        return 0;
    }
}
