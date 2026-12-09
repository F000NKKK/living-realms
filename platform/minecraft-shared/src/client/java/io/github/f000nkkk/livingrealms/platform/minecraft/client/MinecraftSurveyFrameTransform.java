package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyFrameTransform;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuWirePlan;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/**
 * Render-owner adapter for extracted camera state, not the live simulation camera.
 * No frame hook is installed; caller must select the matching world render pass.
 */
final class MinecraftSurveyFrameTransform {
    private final float[] projection = new float[SurveyGpuWirePlan.MATRIX_ELEMENTS];
    private final float[] view = new float[SurveyGpuWirePlan.MATRIX_ELEMENTS];

    Result<Unit, SurveyFrameTransform.Error> compose(CameraRenderState camera, BlockPoint anchor, float[] target) {
        requireNonNull(camera);
        if (!camera.initialized || camera.isPanoramicMode || camera.isFrustumCaptured || camera.pos == null) {
            return err(SurveyFrameTransform.Error.CAMERA);
        }
        camera.projectionMatrix.get(projection);
        camera.viewRotationMatrix.get(view);
        return SurveyFrameTransform.compose(projection, view, anchor,
                camera.pos.x, camera.pos.y, camera.pos.z, target);
    }
}
