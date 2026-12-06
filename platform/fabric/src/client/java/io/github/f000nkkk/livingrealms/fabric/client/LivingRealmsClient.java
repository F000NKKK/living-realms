package io.github.f000nkkk.livingrealms.fabric.client;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientOverlay;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.RealmOverlayPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class LivingRealmsClient implements ClientModInitializer {

    private final RealmClientOverlay overlay = new RealmClientOverlay();

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(RealmOverlayPayload.TYPE,
                (payload, context) -> overlay.accept(payload.frame()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> overlay.clear());
        ClientTickEvents.END_CLIENT_TICK.register(overlay::tick);
    }
}
