package io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequestOrigin;
import java.util.function.Function;
import java.util.function.Predicate;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static java.util.Objects.requireNonNull;

/** Common play-request adapter. Call on the server owner thread with the packet's independent origin. */
public final class WandUiRequestHandler<C> {

    private static final Logger LOGGER = LoggerFactory.getLogger(WandUiRequestHandler.class);
    private static final String ACTION_UNAVAILABLE = "message.livingrealms.realm.ui_action_unavailable";

    private final MinecraftRealmZones zones;
    private final Function<ServerPlayer, C> currentOrigin;
    private final Predicate<C> connected;

    public WandUiRequestHandler(MinecraftRealmZones zones, Function<ServerPlayer, C> currentOrigin,
            Predicate<C> connected) {
        this.zones = requireNonNull(zones);
        this.currentOrigin = requireNonNull(currentOrigin);
        this.connected = requireNonNull(connected);
    }

    public void accept(ServerPlayer player, C origin, UiRequest<WandUiAction> request) {
        requireNonNull(player);
        requireNonNull(origin);
        requireNonNull(request);
        // Packet origin must be captured by the loader, not reconstructed from the player.
        // Reject stale/dead connections before any ingress admission or domain action.
        if (!UiRequestOrigin.admits(origin, currentOrigin.apply(player), () -> connected.test(origin))) {
            return;
        }
        try {
            zones.handleUiRequest(player, request);
        } catch (CommandSyntaxException failure) {
            // The domain adapter still reuses command-source feedback. Never expose parser internals.
            LOGGER.debug("Wand UI action failed in the command-source adapter", failure);
            player.sendSystemMessage(Component.translatable(ACTION_UNAVAILABLE));
        }
    }
}
