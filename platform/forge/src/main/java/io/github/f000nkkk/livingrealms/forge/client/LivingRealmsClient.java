package io.github.f000nkkk.livingrealms.forge.client;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;

/** Loaded only on the physical client. Network callbacks arrive on the main thread. */
public final class LivingRealmsClient {

    private LivingRealmsClient() {}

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
