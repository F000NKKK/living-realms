package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandClientUi;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientSurveyDownload;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyNativeProjection;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyViewWindow;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlay;
import net.minecraft.client.Minecraft;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Created on the client tick thread, with one owned LRMS download and no packet queue. */
final class RealmClientSurveyFeature {

    private static final long CLIENT_BYTES = 14L * SampleArchiveCodec.MAX_BLOCKS;
    private final SurveyViewWindow viewWindow = new SurveyViewWindow();

    private final RealmClientSurveyChannel channel;
    private final ClientSurveyDownload download = new ClientSurveyDownload(ProcessMemoryBudget.child(CLIENT_BYTES));
    private record Project(UUID surveyId, Cuboid bounds) {}

    private Option<Project> project = none();
    private Option<ClientSurveyDownload.Context> current = none();

    RealmClientSurveyFeature(RealmClientSurveyChannel channel) {
        this.channel = channel;
    }

    private static Option<Project> projectHint(ClientZoneOverlay overlay) {
        for (var outline : overlay.visible().outlines()) {
            if (outline.rgb() == ZoneOverlay.PROJECT_COLOR) {
                return overlay.surveyId().map(id -> new Project(id, outline.bounds()));
            }
        }
        return none();
    }

    private void synchronize(Minecraft client, WandClientUi ui, ClientZoneOverlay overlay) {
        var hint = projectHint(overlay);
        if (!project.equals(hint)) {
            clear();
            project = hint;
        }
        current = ui.surveyEnabled() ? hint.andThen(ignored -> ui.surveyContext(client)) : none();
        if (download.synchronize(current)) {
            channel.clear();
            viewWindow.clear();
        }
    }

    void tick(Minecraft client, WandClientUi ui, ClientZoneOverlay overlay) {
        synchronize(client, ui, overlay);
        if (ui.consumeSurveyRefresh(current)) {
            channel.clear();
            current.inspect(download::restart);
        }
        if (download.state() == ClientSurveyDownload.State.WAITING && !channel.pending()) {
            download.transportFailed();
        }
        download.nextRequest().inspect(request -> {
            boolean queued = channel.request(request, delivery -> {
                synchronize(client, ui, overlay);
                if (project.isSomeAnd(hint -> hint.surveyId().equals(delivery.page().surveyId())
                        && hint.bounds().equals(delivery.scope().bounds()))) {
                    download.accept(current, delivery);
                } else {
                    download.transportFailed();
                }
            });
            if (!queued) {
                download.transportFailed();
            }
        });
        channel.tick(client);
        ui.updateSurveyStatus(current, download.status());
    }

    <T> Option<SurveyViewWindow.Window> prepare(Minecraft client, SurveyNativeProjection<T> projection) {
        if (client.player == null || current.isNone()) {
            viewWindow.clear();
            projection.clear();
            return none();
        }
        var pos = client.player.blockPosition();
        var window = viewWindow.update(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()));
        download.prepareRender(current, projection, window.retained());
        return some(window);
    }

    void clear() {
        channel.clear();
        download.clear();
        viewWindow.clear();
        project = none();
        current = none();
    }
}
