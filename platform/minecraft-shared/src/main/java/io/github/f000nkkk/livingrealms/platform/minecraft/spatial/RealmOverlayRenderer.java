package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.FoundingBlocks;
import java.util.List;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.OverlaySchedule;
import io.github.f000nkkk.livingrealms.platform.spatial.SampleCaptureService;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Bounded private overlay with typed transport and no persistent particle fallback. */
final class RealmOverlayRenderer {

    private static final int RADIUS = 16;

    private final RealmOverlayTransport transport;
    private final OverlaySchedule schedule = new OverlaySchedule();
    private long sequence;

    RealmOverlayRenderer(RealmOverlayTransport transport) {
        this.transport = transport;
    }

    void tick(MinecraftServer server, MinecraftRealmZones zones) {
        var players = server.getPlayerList().getPlayers();
        int index = schedule.next(players.size());
        if (index == OverlaySchedule.NO_PLAYER) {
            return;
        }
        var player = players.get(index);
        if (FoundingBlocks.holdingMarker(player)) {
            var preview = zones.foundingPreview(player);
            preview.match(bounds -> sendFounding(player, bounds), () ->
                    transport.send(player, new ZoneOverlayFrame(MinecraftRealmZones.dimension(player.level()),
                            new ZoneOverlay(List.of()), ++sequence)));
            return;
        }
        if (player.getMainHandItem().getItem() instanceof RealmWandItem
                || player.getOffhandItem().getItem() instanceof RealmWandItem) {
            render(player, zones);
        }
    }

    boolean sendFounding(ServerPlayer player, Cuboid bounds) {
        return transport.send(player, new ZoneOverlayFrame(MinecraftRealmZones.dimension(player.level()),
                new ZoneOverlay(List.of(new ZoneOverlay.Outline(bounds, ZoneOverlay.PLACEMENT_COLOR))), ++sequence));
    }

    private void render(ServerPlayer player, MinecraftRealmZones zones) {
        var pos = player.blockPosition();
        var interest = new Cuboid(new BlockPoint(pos.getX() - RADIUS, pos.getY() - RADIUS, pos.getZ() - RADIUS),
                new BlockPoint(pos.getX() + RADIUS, pos.getY() + RADIUS, pos.getZ() + RADIUS));
        var rail = zones.railPreview(player, interest);
        if (rail.isSome()) {
            transport.send(player, new ZoneOverlayFrame(MinecraftRealmZones.dimension(player.level()),
                    rail.toOptional().orElseThrow(), ++sequence));
            return;
        }
        var publication = zones.completedPublication(player).ok();
        var completed = publication.map(SampleCaptureService.CompletedPublication::survey);
        var overlay = ZoneOverlay.capture(zones.access(player), zones.selectionPreview(player), interest,
                zone -> zones.isLayerVisible(player, zone), zones.overlayTarget(player),
                completed.map(value -> value.bounds()),
                completed.map(value -> value.markers()).unwrapOr(StraightSamplePlan.Markers.EMPTY));
        var surveyId = publication.filter(value -> value.survey().bounds().intersects(interest))
                .map(SampleCaptureService.CompletedPublication::surveyId);
        transport.send(player, new ZoneOverlayFrame(MinecraftRealmZones.dimension(player.level()), overlay, ++sequence, surveyId));
    }
}
