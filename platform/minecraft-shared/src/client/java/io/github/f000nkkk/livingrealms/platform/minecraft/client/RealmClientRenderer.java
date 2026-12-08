package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.platform.spatial.RenderProjectionCache;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

/** Client-thread cache of native render data; submission remains in the vanilla per-tick collector. */
final class RealmClientRenderer {

    private record NativeBox(AABB bounds, GizmoStyle style) {}

    private final RenderProjectionCache<NativeBox> cache = new RenderProjectionCache<>(RealmClientRenderer::project);
    private final RenderProjectionCache<NativeBox> previewCache = new RenderProjectionCache<>(RealmClientRenderer::project);

    void clear() {
        cache.clear();
        previewCache.clear();
    }

    void submit(Minecraft client, ZoneRenderGeometry geometry, ZoneRenderGeometry preview) {
        if (client.level == null) {
            clear();
            return;
        }
        // Release expired/closed channels even when frozen level ticks cannot drain the collector.
        boolean noGeometry = cache.discardIfEmpty(geometry);
        boolean noPreview = previewCache.discardIfEmpty(preview);
        if ((noGeometry && noPreview) || !client.level.tickRateManager().runsNormally()) {
            return;
        }
        var boxes = noGeometry ? java.util.List.<NativeBox>of() : cache.prepare(geometry);
        var draft = noPreview ? java.util.List.<NativeBox>of() : previewCache.prepare(preview);
        try (var ignored = client.collectPerTickGizmos()) {
            draw(boxes);
            draw(draft);
        }
    }

    private static void draw(java.util.List<NativeBox> boxes) {
        for (int i = 0; i < boxes.size(); i++) {
            var box = boxes.get(i);
            Gizmos.cuboid(box.bounds(), box.style());
        }
    }

    private static NativeBox project(ZoneRenderGeometry.Box box) {
        var bounds = new AABB(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ());
        var style = GizmoStyle.strokeAndFill(box.strokeArgb(), box.strokeWidth(), box.fillArgb());
        return new NativeBox(bounds, style);
    }
}
