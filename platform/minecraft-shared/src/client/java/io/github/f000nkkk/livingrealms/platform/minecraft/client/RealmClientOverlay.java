package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;

/** Client-thread overlay lifecycle shared by loader adapters. */
public final class RealmClientOverlay {

    private final ClientZoneOverlay overlay = new ClientZoneOverlay();
    private final RealmClientRenderer renderer = new RealmClientRenderer();

    public void accept(ZoneOverlayFrame frame) {
        var client = Minecraft.getInstance();
        if (client.level == null || !holdingWand(client)
                || !frame.dimension().toString().equals(client.level.dimension().identifier().toString())) {
            clear();
            return;
        }
        overlay.accept(frame);
    }

    public void clear() {
        overlay.clear();
        renderer.clear();
    }

    private static boolean holdingWand(Minecraft client) {
        return client.player != null && (client.player.getMainHandItem().getItem() instanceof RealmWandItem
                || client.player.getOffhandItem().getItem() instanceof RealmWandItem);
    }

    public void tick(Minecraft client) {
        if (client.level == null || !holdingWand(client)) {
            clear();
            return;
        }
        var dimension = NamespacedId.parse(client.level.dimension().identifier().toString());
        dimension.match(id -> {
            overlay.tick(id, true);
            renderer.submit(client, overlay.geometry());
            return true;
        }, error -> {
            clear();
            return false;
        });
    }
}
