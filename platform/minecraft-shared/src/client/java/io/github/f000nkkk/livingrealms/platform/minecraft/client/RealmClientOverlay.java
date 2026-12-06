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
        overlay.accept(frame);
    }

    public void clear() {
        overlay.clear();
        renderer.clear();
    }

    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            clear();
            return;
        }
        var dimension = NamespacedId.parse(client.level.dimension().identifier().toString());
        dimension.match(id -> {
            overlay.tick(id, client.player.getMainHandItem().getItem() instanceof RealmWandItem
                    || client.player.getOffhandItem().getItem() instanceof RealmWandItem);
            renderer.submit(client, overlay.geometry());
            return true;
        }, error -> {
            clear();
            return false;
        });
    }
}
