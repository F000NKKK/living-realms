package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Comparator;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** Command interface for independent, session-local layer visibility. */
final class RealmLayerCommands {

    private static final String LAYER = "layer";
    private static final String MESSAGE = "message.livingrealms.realm.";

    private enum Action { SHOW, HIDE, TOGGLE }

    private RealmLayerCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> attach(
            LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        return root.then(Commands.literal("layers")
                .executes(context -> list(context.getSource(), zones))
                .then(action("show", zones, Action.SHOW))
                .then(action("hide", zones, Action.HIDE))
                .then(action("toggle", zones, Action.TOGGLE))
                .then(Commands.literal("reset").executes(context -> reset(context.getSource(), zones))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> action(
            String name, MinecraftRealmZones zones, Action action) {
        return Commands.literal(name).then(Commands.argument(LAYER, StringArgumentType.greedyString())
                .suggests((context, builder) -> {
                    if (zones.isAvailable()) {
                        for (var layer : zones.layerCatalog()) {
                            if (layer.toString().startsWith(builder.getRemaining())) {
                                builder.suggest(layer.toString());
                            }
                        }
                    }
                    return builder.buildFuture();
                })
                .executes(context -> change(context, zones, action)));
    }

    private static int list(CommandSourceStack source, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        var sorted = zones.layerCatalog().stream().sorted(Comparator.comparing(NamespacedId::toString)).toList();
        for (var layer : sorted) {
            report(source, layer, zones.layerVisible(player, layer));
        }
        return sorted.size();
    }

    private static int change(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones,
            Action action) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        return NamespacedId.parse(StringArgumentType.getString(context, LAYER)).match(layer -> {
            if (!zones.layerCatalog().contains(layer)) {
                return reject(source, "invalid_layer");
            }
            boolean visible = switch (action) {
                case SHOW -> true;
                case HIDE -> false;
                case TOGGLE -> !zones.layerVisible(player, layer);
            };
            if (!zones.setLayerVisible(player, layer, visible)) {
                return reject(source, "layer_capacity");
            }
            report(source, layer, visible);
            return 1;
        }, error -> reject(source, "invalid_layer"));
    }

    private static void report(CommandSourceStack source, NamespacedId layer, boolean visible) {
        source.sendSuccess(() -> Component.translatable(MESSAGE + (visible ? "layer_shown" : "layer_hidden"),
                layer.toString()), false);
    }

    private static int reset(CommandSourceStack source, MinecraftRealmZones zones)
            throws CommandSyntaxException {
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
