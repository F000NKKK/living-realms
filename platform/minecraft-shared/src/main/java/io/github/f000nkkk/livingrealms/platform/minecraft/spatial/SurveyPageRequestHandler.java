package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDelivery;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequest;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequestOrigin;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/** Owner-thread adapter with independently captured loader origin and private response routing. */
public final class SurveyPageRequestHandler<C> {

    @FunctionalInterface
    public interface Transport {
        void send(ServerPlayer player, SurveyPageDelivery delivery);
    }

    private final MinecraftRealmZones zones;
    private final Function<ServerPlayer, C> currentOrigin;
    private final Predicate<C> connected;
    private final Transport transport;

    public SurveyPageRequestHandler(MinecraftRealmZones zones, Function<ServerPlayer, C> currentOrigin,
            Predicate<C> connected, Transport transport) {
        this.zones = requireNonNull(zones);
        this.currentOrigin = requireNonNull(currentOrigin);
        this.connected = requireNonNull(connected);
        this.transport = requireNonNull(transport);
    }

    public void accept(ServerPlayer player, C origin, SurveyPageRequest request) {
        requireNonNull(player);
        requireNonNull(request);
        if (!UiRequestOrigin.admits(origin, currentOrigin.apply(player), () -> connected.test(origin))) {
            return;
        }
        zones.surveyPage(player, request).inspect(delivery -> transport.send(player, delivery));
    }
}
