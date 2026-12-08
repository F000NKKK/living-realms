package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.platform.spatial.SurveyExchange;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequestOrigin;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/** Owner-thread adapter with independently captured loader origin and private response routing. */
public final class SurveyPageRequestHandler<C> {

    @FunctionalInterface
    public interface Transport {
        void send(ServerPlayer player, SurveyExchange.Reply delivery);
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

    public void accept(ServerPlayer player, C origin, SurveyExchange.Request request) {
        requireNonNull(player);
        requireNonNull(request);
        if (!UiRequestOrigin.admits(origin, currentOrigin.apply(player), () -> connected.test(origin))) {
            return;
        }
        zones.surveyPage(player, request.request()).inspect(delivery ->
                transport.send(player, new SurveyExchange.Reply(request.attempt(), delivery)));
    }
}
