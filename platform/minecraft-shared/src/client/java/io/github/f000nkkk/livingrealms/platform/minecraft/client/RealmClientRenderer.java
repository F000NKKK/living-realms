package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

/** Uses vanilla geometry collection, compatible with the game's selected graphics backend. */
final class RealmClientRenderer {

    private RealmClientRenderer() {}

    static void submit(Minecraft client, ZoneRenderGeometry geometry) {
        // Frozen level ticks may not drain the vanilla collector. Do not accumulate submissions.
        if (client.level == null || !client.level.tickRateManager().runsNormally()
                || geometry.boxes().isEmpty()) {
            return;
        }
        try (var ignored = client.collectPerTickGizmos()) {
            for (var box : geometry.boxes()) {
                var bounds = new AABB(box.minX(), box.minY(), box.minZ(),
                        box.maxX(), box.maxY(), box.maxZ());
                var style = GizmoStyle.strokeAndFill(box.strokeArgb(), box.strokeWidth(), box.fillArgb());
                Gizmos.cuboid(bounds, style);
            }
        }
    }
}
