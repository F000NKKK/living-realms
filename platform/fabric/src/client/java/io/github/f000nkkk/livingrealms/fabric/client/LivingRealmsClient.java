package io.github.f000nkkk.livingrealms.fabric.client;

import io.github.f000nkkk.livingrealms.fabric.network.RealmOverlayPayload;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientZoneOverlay;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class LivingRealmsClient implements ClientModInitializer {

    private final ClientZoneOverlay overlay = new ClientZoneOverlay();

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(RealmOverlayPayload.TYPE,
                (payload, context) -> overlay.accept(payload.frame()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> overlay.clear());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.level == null) {
                overlay.clear();
                return;
            }
            var dimension = NamespacedId.parse(client.level.dimension().identifier().toString());
            dimension.match(id -> {
                overlay.tick(id, client.player.getMainHandItem().getItem() instanceof RealmWandItem
                        || client.player.getOffhandItem().getItem() instanceof RealmWandItem);
                RealmClientRenderer.submit(client, overlay.geometry());
                return true;
            }, error -> {
                overlay.clear();
                return false;
            });
        });
    }
}
