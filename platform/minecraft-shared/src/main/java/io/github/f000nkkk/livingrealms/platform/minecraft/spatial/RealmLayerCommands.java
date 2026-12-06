package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** Temporary command interface for independent, session-local layer visibility. */
final class RealmLayerCommands {

    private static final String LAYER = "layer";
    private static final String MESSAGE = "message.livingrealms.realm.";

    private RealmLayerCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> attach(
            LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        return root.then(Commands.literal("layers")
                .then(Commands.literal("show").then(Commands.argument(LAYER, StringArgumentType.greedyString())
                        .executes(context -> change(context, zones, true))))
                .then(Commands.literal("hide").then(Commands.argument(LAYER, StringArgumentType.greedyString())
                        .executes(context -> change(context, zones, false))))
                .then(Commands.literal("reset").executes(context -> reset(context, zones))));
    }

    private static int change(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones,
            boolean visible) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        return NamespacedId.parse(StringArgumentType.getString(context, LAYER)).match(layer -> {
            if (!zones.setLayerVisible(player, layer, visible)) {
                return reject(source, "invalid_layer");
            }
            source.sendSuccess(() -> Component.translatable(MESSAGE + (visible ? "layer_shown" : "layer_hidden"),
                    layer.toString()), false);
            return 1;
        }, error -> reject(source, "invalid_layer"));
    }

    private static int reset(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        zones.resetLayers(player);
        source.sendSuccess(() -> Component.translatable(MESSAGE + "layers_reset"), false);
        return 1;
    }

    private static int reject(CommandSourceStack source, String suffix) {
        source.sendFailure(Component.translatable(MESSAGE + suffix));
        return 0;
    }
}
