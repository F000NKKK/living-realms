package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

/** Client-thread cache of native render data; submission remains in the vanilla per-tick collector. */
final class RealmClientRenderer {

    private record NativeBox(AABB bounds, GizmoStyle style) {}

    private ZoneRenderGeometry source;
    private List<NativeBox> boxes = List.of();

    void clear() {
        source = null;
        boxes = List.of();
    }

    void submit(Minecraft client, ZoneRenderGeometry geometry) {
        if (geometry.boxes().isEmpty()) {
            clear();
            return;
        }
        // Frozen level ticks may not drain the vanilla collector. Do not accumulate submissions.
        if (client.level == null || !client.level.tickRateManager().runsNormally()) {
            return;
        }
        prepare(geometry);
        try (var ignored = client.collectPerTickGizmos()) {
            for (var box : boxes) {
                Gizmos.cuboid(box.bounds(), box.style());
            }
        }
    }

    private void prepare(ZoneRenderGeometry geometry) {
        // ClientZoneOverlay preserves geometry identity for identical frames.
        if (source == geometry) {
            return;
        }
        var prepared = new ArrayList<NativeBox>(geometry.boxes().size());
        for (var box : geometry.boxes()) {
            var bounds = new AABB(box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ());
            var style = GizmoStyle.strokeAndFill(box.strokeArgb(), box.strokeWidth(), box.fillArgb());
            prepared.add(new NativeBox(bounds, style));
        }
        boxes = List.copyOf(prepared);
        source = geometry;
    }
}
