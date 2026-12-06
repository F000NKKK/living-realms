package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlay;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneWireframe;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;

/** First-stage private overlay using vanilla clientbound particles, no custom channel. */
final class RealmOverlayRenderer {

    private static final int PERIOD_TICKS = 10;
    private static final int PLAYERS_PER_PASS = 4;
    private static final int RADIUS = 16;
    private static final float PARTICLE_SCALE = 0.8f;

    private final RealmOverlayTransport transport;
    private int countdown;
    private int cursor;

    RealmOverlayRenderer(RealmOverlayTransport transport) {
        this.transport = transport;
    }

    void tick(MinecraftServer server, MinecraftRealmZones zones) {
        if (countdown > 0) {
            countdown--;
            return;
        }
        countdown = PERIOD_TICKS - 1;
        var players = server.getPlayerList().getPlayers();
        int count = players.size();
        if (count == 0) {
            cursor = 0;
            return;
        }
        cursor %= count;
        for (int i = 0; i < Math.min(count, PLAYERS_PER_PASS); i++) {
            var player = players.get(cursor);
            cursor = (cursor + 1) % count;
            if (player.getMainHandItem().getItem() instanceof RealmWandItem
                    || player.getOffhandItem().getItem() instanceof RealmWandItem) {
                render(player, zones);
            }
        }
    }

    private void render(ServerPlayer player, MinecraftRealmZones zones) {
        var pos = player.blockPosition();
        var interest = new Cuboid(new BlockPoint(pos.getX() - RADIUS, pos.getY() - RADIUS, pos.getZ() - RADIUS),
                new BlockPoint(pos.getX() + RADIUS, pos.getY() + RADIUS, pos.getZ() + RADIUS));
        var overlay = ZoneOverlay.capture(zones.access(player), zones.selectionPreview(player), interest);
        if (transport.send(player, new ZoneOverlayFrame(MinecraftRealmZones.dimension(player.level()), overlay))) {
            return;
        }
        ServerLevel level = player.level();
        for (var outline : overlay.outlines()) {
            var dust = new DustParticleOptions(outline.rgb(), PARTICLE_SCALE);
            for (var point : ZoneWireframe.points(outline.bounds())) {
                // Only the authorized player is the recipient; no broadcast or chunk loading.
                level.sendParticles(player, dust, false, false, point.x(), point.y(), point.z(), 1, 0, 0, 0, 0);
            }
        }
    }
}
