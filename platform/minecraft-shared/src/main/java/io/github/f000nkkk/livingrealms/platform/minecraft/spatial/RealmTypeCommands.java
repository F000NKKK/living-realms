package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** Select a zone type without creating a zone. */
final class RealmTypeCommands {

    private static final String TYPE = "type";
    private static final String MESSAGE = "message.livingrealms.realm.";

    private RealmTypeCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> attach(
            LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        return root.then(Commands.literal(TYPE)
                .executes(context -> current(context.getSource(), zones))
                .then(Commands.argument(TYPE, StringArgumentType.greedyString())
                        .suggests((context, builder) -> {
                            for (var type : zones.zoneTypes()) {
                                if (type.toString().startsWith(builder.getRemaining())) {
                                    builder.suggest(type.toString());
                                }
                            }
                            return builder.buildFuture();
                        })
                        .executes(context -> change(context.getSource(), zones,
                                StringArgumentType.getString(context, TYPE)))));
    }

    private static int current(CommandSourceStack source, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        return report(source, zones.selectedType(player));
    }

    private static int change(CommandSourceStack source, MinecraftRealmZones zones, String value)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        return NamespacedId.parse(value).match(type -> {
            if (!zones.zoneTypes().contains(type)) {
                return reject(source, "invalid_type");
            }
            if (!zones.setSelectedType(player, type)) {
                return reject(source, "type_capacity");
            }
            return report(source, type);
        }, error -> reject(source, "invalid_type"));
    }

    private static int report(CommandSourceStack source, NamespacedId type) {
        source.sendSuccess(() -> Component.translatable(MESSAGE + "type_current", type.toString()), false);
        return 1;
    }

    private static int reject(CommandSourceStack source, String suffix) {
        source.sendFailure(Component.translatable(MESSAGE + suffix));
        return 0;
    }
}
