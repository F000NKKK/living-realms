package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.GuideScale;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Ray;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Vector;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialViewportRay;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialViewportRay.ClipRow;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Screen-owned camera snapshot. Never retain the mutable vanilla render state across input events. */
final class MinecraftWandViewport {
    private final Matrix4f combined = new Matrix4f();
    private final Matrix4f previous = new Matrix4f();
    private final Matrix4f inverse = new Matrix4f();
    private Option<SpatialViewportRay.Frame> frame = none();
    private int width;
    private int height;
    private Option<SpatialViewportRay.Frame> rayFrame = none();
    private Option<Ray> cachedRay = none();
    private double rayX;
    private double rayY;
    private int rayWidth;
    private int rayHeight;
    private static final int NO_CORNER = -1;
    private int scaleCorner = NO_CORNER;
    private GuideScale previousScale = GuideScale.NEAR;

    void clear() {
        frame = none();
        rayFrame = none();
        cachedRay = none();
        scaleCorner = NO_CORNER;
        previousScale = GuideScale.NEAR;
    }

    void capture(Minecraft client, int guiWidth, int guiHeight) {
        var render = client.gameRenderer.gameRenderState();
        var camera = render.levelRenderState.cameraRenderState;
        if (client.level == null || !render.shouldRenderLevel || !camera.initialized
                || camera.isPanoramicMode || guiWidth <= 0 || guiHeight <= 0) {
            clear();
            return;
        }
        var eye = camera.pos;
        if (!Double.isFinite(eye.x) || !Double.isFinite(eye.y) || !Double.isFinite(eye.z)) {
            clear();
            return;
        }
        combined.set(camera.projectionMatrix).mul(camera.viewRotationMatrix);
        width = guiWidth;
        height = guiHeight;
        if (combined.equals(previous) && frame.isSomeAnd(existing ->
                existing.eye().x() == eye.x && existing.eye().y() == eye.y && existing.eye().z() == eye.z)) {
            return;
        }
        float determinant = combined.determinant();
        if (!combined.isFinite() || !Float.isFinite(determinant) || determinant == 0) {
            clear();
            return;
        }
        inverse.set(combined).invert();
        if (!inverse.isFinite()) {
            clear();
            return;
        }
        previous.set(combined);
        // JOML uses column-major names; ClipRow takes one mathematical row.
        frame = some(new SpatialViewportRay.Frame(new Vector(eye.x, eye.y, eye.z),
                new ClipRow(inverse.m00(), inverse.m10(), inverse.m20(), inverse.m30()),
                new ClipRow(inverse.m01(), inverse.m11(), inverse.m21(), inverse.m31()),
                new ClipRow(inverse.m02(), inverse.m12(), inverse.m22(), inverse.m32()),
                new ClipRow(inverse.m03(), inverse.m13(), inverse.m23(), inverse.m33())));
    }

    GuideScale guideScale(BlockPoint anchor, int logicalCorner) {
        if (!(frame instanceof Some<SpatialViewportRay.Frame>(var snapshot))) {
            scaleCorner = NO_CORNER;
            previousScale = GuideScale.NEAR;
            return previousScale;
        }
        previousScale = scaleCorner == logicalCorner
                ? GuideScale.forEye(snapshot.eye(), anchor, previousScale)
                : GuideScale.forEye(snapshot.eye(), anchor);
        scaleCorner = logicalCorner;
        return previousScale;
    }

    Option<Ray> ray(double x, double y, int guiWidth, int guiHeight) {
        if (width != guiWidth || height != guiHeight) {
            return none();
        }
        if (frame == rayFrame && x == rayX && y == rayY && width == rayWidth && height == rayHeight) {
            return cachedRay;
        }
        cachedRay = frame.andThen(value -> SpatialViewportRay.ray(value, x, y, width, height));
        rayFrame = frame;
        rayX = x;
        rayY = y;
        rayWidth = width;
        rayHeight = height;
        return cachedRay;
    }
}
