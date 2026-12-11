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
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Tick-owned native cache; detailed markers use a verified same-thread frame hook when available. */
final class RealmClientRenderer {

    private static final int SURVEY_FILL_ALPHA = 0x24000000;
    private static final int RGB_MASK = 0x00ffffff;
    private static final float SURVEY_STROKE_WIDTH = 2.0f;
    private static final int WALL_FILL_ALPHA = 0x0c000000;
    private static final int WALL_CHUNK_LINE_ALPHA = 0x59000000;
    private static final int CHUNK_BLOCKS = 16;
    private static final int MAX_CHUNK_DIVISIONS_PER_AXIS = 8;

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

    private record TerritoryWalls(Vec3 northWest, Vec3 northEast, Vec3 southWest,
            Vec3 northEastTop, Vec3 southWestTop, Vec3 southEastTop, GizmoStyle style,
            java.util.List<WallLine> chunkLines, int chunkLineArgb) {
        void draw() {
            Gizmos.rect(northWest, northEastTop, Direction.NORTH, style);
            Gizmos.rect(southWest, southEastTop, Direction.SOUTH, style);
            Gizmos.rect(northWest, southWestTop, Direction.WEST, style);
            Gizmos.rect(northEast, southEastTop, Direction.EAST, style);
            for (var line : chunkLines) Gizmos.line(line.bottom(), line.top(), chunkLineArgb, 1);
        }
    }

    private record WallLine(Vec3 bottom, Vec3 top) {
        static WallLine at(double x, double z, ZoneRenderGeometry.Box bounds) {
            return new WallLine(new Vec3(x, bounds.minY(), z), new Vec3(x, bounds.maxY(), z));
        }
    }

    private static TerritoryWalls projectWalls(ZoneRenderGeometry.Box box) {
        var lines = new java.util.ArrayList<WallLine>(4 * MAX_CHUNK_DIVISIONS_PER_AXIS);
        // Fixed world-space seams give a reference when the camera moves;
        // never scale work with the dimensions of a received outline.
        double x = (Math.floor(box.minX() / CHUNK_BLOCKS) + 1) * CHUNK_BLOCKS;
        double z = (Math.floor(box.minZ() / CHUNK_BLOCKS) + 1) * CHUNK_BLOCKS;
        for (int i = 0; i < MAX_CHUNK_DIVISIONS_PER_AXIS; i++, x += CHUNK_BLOCKS, z += CHUNK_BLOCKS) {
            if (x < box.maxX()) {
                lines.add(WallLine.at(x, box.minZ(), box));
                lines.add(WallLine.at(x, box.maxZ(), box));
            }
            if (z < box.maxZ()) {
                lines.add(WallLine.at(box.minX(), z, box));
                lines.add(WallLine.at(box.maxX(), z, box));
            }
        }
        int rgb = box.strokeArgb() & RGB_MASK;
        return new TerritoryWalls(
                new Vec3(box.minX(), box.minY(), box.minZ()),
                new Vec3(box.maxX(), box.minY(), box.minZ()),
                new Vec3(box.minX(), box.minY(), box.maxZ()),
                new Vec3(box.maxX(), box.maxY(), box.minZ()),
                new Vec3(box.minX(), box.maxY(), box.maxZ()),
                new Vec3(box.maxX(), box.maxY(), box.maxZ()),
                GizmoStyle.strokeAndFill(box.strokeArgb(), box.strokeWidth(), WALL_FILL_ALPHA | rgb),
                java.util.List.copyOf(lines), WALL_CHUNK_LINE_ALPHA | rgb);
    }

    private final RenderProjectionCache<TerritoryWalls> wallsCache =
            new RenderProjectionCache<>(RealmClientRenderer::projectWalls);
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
        wallsCache.clear();
        surveyCache.clear();
    }

    void submit(Minecraft client, ZoneRenderGeometry geometry, ZoneRenderGeometry preview) {
        surveyCache.clear();
        submitPrepared(client, geometry, preview, none());
    }

    /** Founding is drawn as four translucent side planes, not a capped cuboid. */
    void submitFounding(Minecraft client, ZoneRenderGeometry geometry) {
        cache.clear();
        previewCache.clear();
        surveyCache.clear();
        surveyPublication = null;
        RealmSurveyFrameBridge.clearSource();
        if (client.level == null || wallsCache.discardIfEmpty(geometry)
                || !client.level.tickRateManager().runsNormally()) return;
        try (var ignored = client.collectPerTickGizmos()) {
            for (var walls : wallsCache.prepare(geometry)) walls.draw();
        }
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
        wallsCache.clear();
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
