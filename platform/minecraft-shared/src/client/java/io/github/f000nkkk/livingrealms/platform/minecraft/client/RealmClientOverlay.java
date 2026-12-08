package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandScreen;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinatePreview;

/** Client-thread overlay lifecycle shared by loader adapters. */
public final class RealmClientOverlay {

    private final ClientZoneOverlay overlay = new ClientZoneOverlay();
    private final RealmClientRenderer renderer = new RealmClientRenderer();
    private Connection connection;

    public void accept(ZoneOverlayFrame frame) {
        var client = Minecraft.getInstance();
        if (!synchronizeConnection(client)) {
            return;
        }
        if (client.level == null || !holdingWand(client)) {
            suspend();
            return;
        }
        enterWorld(client);
        NamespacedId.parse(client.level.dimension().identifier().toString()).match(
                id -> overlay.acceptForDimension(frame, id), error -> {
                    suspend();
                    return false;
                });
    }

    public void clear() {
        connection = null;
        overlay.clear();
        renderer.clear();
    }

    private void suspend() {
        overlay.suspend();
        renderer.clear();
    }

    private boolean synchronizeConnection(Minecraft client) {
        var listener = client.getConnection();
        if (listener == null) {
            clear();
            return false;
        }
        var active = listener.getConnection();
        if (connection != active) {
            clear();
            connection = active;
        }
        return true;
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
        if (!synchronizeConnection(client)) {
            return;
        }
        if (client.level == null || !holdingWand(client)) {
            suspend();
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
            suspend();
            return false;
        });
    }
}
