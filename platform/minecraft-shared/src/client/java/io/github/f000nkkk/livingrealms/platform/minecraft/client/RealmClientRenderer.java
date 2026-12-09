package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.platform.spatial.SurveyNativeProjection;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyRenderInstances;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyViewWindow;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import io.github.f000nkkk.livingrealms.platform.spatial.RenderProjectionCache;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

/** Tick-owned native cache; detailed markers use a verified same-thread frame hook when available. */
final class RealmClientRenderer {

    private static final int SURVEY_FILL_ALPHA = 0x24000000;
    private static final int RGB_MASK = 0x00ffffff;
    private static final float SURVEY_STROKE_WIDTH = 2.0f;

    private record NativeBox(AABB bounds, GizmoStyle style, int strokeArgb) {

        boolean representative() {
            return strokeArgb == SurveyRenderInstances.PLACEMENT_ARGB
                    || strokeArgb == SurveyRenderInstances.CLEARANCE_ARGB;
        }

        boolean inView(SurveyViewWindow.Window window) {
            return window.includes(bounds.minX, bounds.minY, bounds.minZ);
        }

        boolean sameMarker(NativeBox other) {
            return strokeArgb == other.strokeArgb && bounds.equals(other.bounds);
        }
    }

    private final RenderProjectionCache<NativeBox> cache = new RenderProjectionCache<>(RealmClientRenderer::project);
    private final RenderProjectionCache<NativeBox> previewCache = new RenderProjectionCache<>(RealmClientRenderer::project);

    // Each published tick gets its own authorization identity, invalidated on the
    // next publication/teardown rather than relying on a reused survey UUID.
    private volatile Object surveyPublication;

    Object surveyPublication() {
        return surveyPublication;
    }

    private final SurveyNativeProjection<NativeBox> surveyCache = new SurveyNativeProjection<>(RealmClientRenderer::projectSurvey);

    void clear() {
        surveyPublication = null;
        RealmSurveyFrameBridge.clear();
        cache.clear();
        previewCache.clear();
        surveyCache.clear();
    }

    void submit(Minecraft client, ZoneRenderGeometry geometry, ZoneRenderGeometry preview) {
        surveyCache.clear();
        submitPrepared(client, geometry, preview, none());
    }

    /** Survey caller owns live connection/world/feature validation. */
    void submit(Minecraft client, ZoneRenderGeometry geometry, ZoneRenderGeometry preview,
            RealmClientSurveyFeature survey) {
        if (client.level == null || !client.level.tickRateManager().runsNormally()) {
            surveyCache.clear();
            submitPrepared(client, geometry, preview, none());
            return;
        }
        var visible = survey.prepare(client, surveyCache);
        submitPrepared(client, geometry, preview, visible);
    }

    private void submitPrepared(Minecraft client, ZoneRenderGeometry geometry, ZoneRenderGeometry preview,
            Option<SurveyViewWindow.Window> visible) {
        if (client.level == null) {
            clear();
            return;
        }
        surveyPublication = null;
        RealmSurveyFrameBridge.clearSource();
        // Release expired/closed channels even when frozen level ticks cannot drain the collector.
        boolean noGeometry = cache.discardIfEmpty(geometry);
        boolean noPreview = previewCache.discardIfEmpty(preview);
        if ((noGeometry && noPreview && surveyCache.size() == 0) || !client.level.tickRateManager().runsNormally()) {
            return;
        }
        var boxes = noGeometry ? java.util.List.<NativeBox>of() : cache.prepare(geometry);
        var draft = noPreview ? java.util.List.<NativeBox>of() : previewCache.prepare(preview);
        boolean frame = visible.isSomeAnd(window -> surveyCache.size() > 0
                && publishDetailed(client, window));
        try (var ignored = client.collectPerTickGizmos()) {
            drawOverlay(boxes, visible);
            draw(draft);
            if (!frame) {
                visible.inspect(window -> drawDetailed(window, null));
            }
        }
    }

    private boolean publishDetailed(Minecraft client, SurveyViewWindow.Window window) {
        Object token = MinecraftSurveySnapshots.ENABLED ? new Object() : null;
        boolean published = RealmSurveyFrameBridge.publish(client, (frustum, state, connection, world) -> {
            drawDetailed(window, frustum);
            if (token != null && token == surveyPublication && frustum != null) {
                MinecraftSurveySnapshots.capture(state, connection, world, token,
                        target -> copyVisible(window, frustum, target));
            }
        });
        if (published) {
            surveyPublication = token;
        }
        return published;
    }

    private int copyVisible(SurveyViewWindow.Window window, Frustum frustum, int[] target) {
        int count = 0;
        for (int i = 0; i < surveyCache.size(); i++) {
            var box = surveyCache.get(i);
            if (box.inView(window) && frustum.isVisible(box.bounds())) {
                int offset = count * SurveyRenderInstances.INTS_PER_INSTANCE;
                target[offset] = (int) box.bounds().minX;
                target[offset + 1] = (int) box.bounds().minY;
                target[offset + 2] = (int) box.bounds().minZ;
                target[offset + 3] = box.strokeArgb();
                count++;
            }
        }
        return count;
    }

    private void drawDetailed(SurveyViewWindow.Window window, Frustum frustum) {
        for (int i = 0; i < surveyCache.size(); i++) {
            var box = surveyCache.get(i);
            if (box.inView(window) && (frustum == null || frustum.isVisible(box.bounds()))) {
                Gizmos.cuboid(box.bounds(), box.style());
            }
        }
    }

    /** Only suppress an exact representative already present in native detailed geometry. */
    private void drawOverlay(java.util.List<NativeBox> boxes, Option<SurveyViewWindow.Window> visible) {
        for (int i = 0; i < boxes.size(); i++) {
            var box = boxes.get(i);
            if (!box.representative() || !visible.isSomeAnd(box::inView)
                    || !surveyCache.anyMatch(box::sameMarker)) {
                Gizmos.cuboid(box.bounds(), box.style());
            }
        }
    }

    private static void draw(java.util.List<NativeBox> boxes) {
        for (int i = 0; i < boxes.size(); i++) {
            var box = boxes.get(i);
            Gizmos.cuboid(box.bounds(), box.style());
        }
    }

    private static NativeBox projectSurvey(int x, int y, int z, int argb) {
        // Widen before adding the outer face, including Integer.MAX_VALUE.
        var bounds = new AABB(x, y, z, (double) x + 1, (double) y + 1, (double) z + 1);
        var style = GizmoStyle.strokeAndFill(argb, SURVEY_STROKE_WIDTH, SURVEY_FILL_ALPHA | (argb & RGB_MASK));
        return new NativeBox(bounds, style, argb);
    }

    private static NativeBox project(ZoneRenderGeometry.Box box) {
        var bounds = new AABB(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ());
        var style = GizmoStyle.strokeAndFill(box.strokeArgb(), box.strokeWidth(), box.fillArgb());
        return new NativeBox(bounds, style, box.strokeArgb());
    }
}
