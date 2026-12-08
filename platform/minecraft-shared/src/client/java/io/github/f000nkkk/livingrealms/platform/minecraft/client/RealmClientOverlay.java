package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandScreen;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinatePreview;

/** Client-thread overlay lifecycle shared by loader adapters. */
public final class RealmClientOverlay {

    private final ClientZoneOverlay overlay = new ClientZoneOverlay();
    private final RealmClientRenderer renderer = new RealmClientRenderer();

    public void accept(ZoneOverlayFrame frame) {
        var client = Minecraft.getInstance();
        if (client.level == null || !holdingWand(client)) {
            clear();
            return;
        }
        enterWorld(client);
        NamespacedId.parse(client.level.dimension().identifier().toString()).match(
                id -> overlay.acceptForDimension(frame, id), error -> {
                    clear();
                    return false;
                });
    }

    public void clear() {
        overlay.clear();
        renderer.clear();
    }

    private void enterWorld(Minecraft client) {
        if (overlay.enterWorld(client.level)) {
            renderer.clear();
        }
    }

    private static boolean holdingWand(Minecraft client) {
        return client.player != null && RealmWandItem.holdingWand(client.player);
    }

    public void tick(Minecraft client) {
        if (client.level == null || !holdingWand(client)) {
            clear();
            return;
        }
        enterWorld(client);
        var dimension = NamespacedId.parse(client.level.dimension().identifier().toString());
        dimension.match(id -> {
            overlay.tick(id, true);
            var preview = client.gui.screen() instanceof WandScreen screen && client.gui.overlay() == null
                    ? screen.coordinatePreview(id) : WandCoordinatePreview.EMPTY;
            renderer.submit(client, overlay.geometry(), preview);
            return true;
        }, error -> {
            clear();
            return false;
        });
    }
}
