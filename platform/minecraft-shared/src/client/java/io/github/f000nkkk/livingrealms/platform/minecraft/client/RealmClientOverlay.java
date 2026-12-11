package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.FoundingBlocks;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandScreen;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandClientUi;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinatePreview;

/** Client-thread overlay lifecycle shared by loader adapters. */
public final class RealmClientOverlay {

    private final ClientZoneOverlay overlay = new ClientZoneOverlay();
    private final RealmClientRenderer renderer = new RealmClientRenderer();
    private Connection connection;
    private RealmClientSurveyFeature survey;

    public void accept(ZoneOverlayFrame frame) {
        var client = Minecraft.getInstance();
        if (!synchronizeConnection(client)) {
            return;
        }
        if (client.level == null || !holdingOverlayItem(client)) {
            suspend();
            return;
        }
        enterWorld(client);
        if (frame.founding() != FoundingBlocks.holdingMarker(client.player)) {
            return;
        }
        NamespacedId.parse(client.level.dimension().identifier().toString()).match(
                id -> {
                    var previous = overlay.surveyId();
                    boolean accepted = overlay.acceptForDimension(frame, id);
                    if (accepted && !previous.equals(overlay.surveyId())) {
                        clearSurvey();
                        renderer.clear();
                    }
                    return accepted;
                }, error -> {
                    suspend();
                    return false;
                });
    }

    public void clear() {
        connection = null;
        overlay.clear();
        clearSurvey();
        renderer.clear();
    }

    private void suspend() {
        overlay.suspend();
        clearSurvey();
        renderer.clear();
    }

    private void clearSurvey() {
        if (survey != null) {
            survey.clear();
        }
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
            clearSurvey();
            renderer.clear();
        }
    }

    private static boolean holdingOverlayItem(Minecraft client) {
        return client.player != null && (RealmWandItem.holdingWand(client.player)
                || FoundingBlocks.holdingMarker(client.player));
    }

    public void tick(Minecraft client, WandClientUi ui, RealmClientSurveyChannel channel) {
        if (survey == null) {
            survey = new RealmClientSurveyFeature(channel);
        }
        if (!synchronizeConnection(client)) {
            return;
        }
        if (client.level == null || !holdingOverlayItem(client)) {
            suspend();
            return;
        }
        enterWorld(client);
        var dimension = NamespacedId.parse(client.level.dimension().identifier().toString());
        dimension.match(id -> {
            overlay.tick(id, true);
            var preview = client.gui.screen() instanceof WandScreen screen && client.gui.overlay() == null
                    ? screen.coordinatePreview(id) : WandCoordinatePreview.EMPTY;
            if (FoundingBlocks.holdingMarker(client.player)) {
                clearSurvey();
                renderer.submitFounding(client, overlay.founding() ? overlay.geometry() : WandCoordinatePreview.EMPTY);
            } else {
                if (overlay.founding()) {
                    overlay.suspend();
                }
                survey.tick(client, ui, overlay);
                renderer.submit(client, overlay.geometry(), preview, survey);
            }
            return true;
        }, error -> {
            suspend();
            return false;
        });
    }
}
