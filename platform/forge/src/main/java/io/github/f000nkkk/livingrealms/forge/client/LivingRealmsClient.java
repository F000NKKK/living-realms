package io.github.f000nkkk.livingrealms.forge.client;

import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraftforge.network.Channel;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandClientUi;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandHudRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.event.TickEvent;

/** Loaded only on the physical client. Network callbacks arrive on the main thread. */
public final class LivingRealmsClient {

    private LivingRealmsClient() {}

    private static WandClientUi wandUi;

    public static void registerWandUi(Channel<CustomPacketPayload> requests) {
        wandUi = new WandClientUi(request -> {
            var listener = Minecraft.getInstance().getConnection();
            if (listener == null || !requests.isRemotePresent(listener.getConnection())) {
                return false;
            }
            requests.send(new WandUiRequestPayload(request), listener.getConnection());
            return true;
        });
        var hud = new WandHudRenderer(wandUi);
        AddGuiOverlayLayersEvent.BUS.addListener(event ->
                event.getLayeredDraw().add(WandHudRenderer.ID, hud::extract));
        TickEvent.ClientTickEvent.Post.BUS.addListener(event -> wandUi.tick(Minecraft.getInstance()));
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> wandUi.clear());
    }

    public static void acceptWandUi(WandUiDelivery state, Connection connection) {
        var listener = Minecraft.getInstance().getConnection();
        if (listener != null && listener.getConnection() == connection) {
            wandUi.accept(state);
        }
    }

    public static BiConsumer<ZoneOverlayFrame, Connection> register() {
        var overlay = new RealmClientOverlay();
        TickEvent.ClientTickEvent.Post.BUS.addListener(event -> overlay.tick(Minecraft.getInstance()));
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> overlay.clear());
        return (frame, connection) -> {
            var listener = Minecraft.getInstance().getConnection();
            if (listener != null && listener.getConnection() == connection) {
                overlay.accept(frame);
            }
        };
    }
}
