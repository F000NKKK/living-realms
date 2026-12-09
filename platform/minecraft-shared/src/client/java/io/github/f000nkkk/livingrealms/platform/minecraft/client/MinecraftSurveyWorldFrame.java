package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.platform.logging.Slf4jLoggerFactory;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyFrameMailbox;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuBatchEncoder;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuWirePlan;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyRenderScope;
import net.minecraft.client.renderer.state.level.LevelRenderState;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/**
 * Diagnostic post-world pass. Standard Gizmos always remain present. The main
 * target and shared command encoder are borrowed from vanilla, never owned.
 * Render owner only; one generation survives until its completion is proven.
 */
public final class MinecraftSurveyWorldFrame {
    public static final boolean ENABLED = ExperimentalFeatures.surveyGpuEnabled();
    private static final String PASS = "Living Realms survey wire";
    private static final NamespacedId CATEGORY = new NamespacedId(LivingRealmsCore.MOD_ID, "survey/gpu");
    private static final Logger LOGGER = new Slf4jLoggerFactory().get(CATEGORY);
    private static final SurveyGpuBatchEncoder.Visibility ALL = (x, y, z) -> true;
    private static Session active;
    private static boolean worldSeen;
    private static boolean disabled;

    private MinecraftSurveyWorldFrame() {}

    private static final class Session {
        final SurveyRenderScope scope;
        final MinecraftSurveyDeviceBuffer device = new MinecraftSurveyDeviceBuffer();
        final MinecraftSurveyWirePipeline pipeline = new MinecraftSurveyWirePipeline(CompareOp.GREATER_THAN_OR_EQUAL);
        final MinecraftSurveyShaderCompiler compiler = new MinecraftSurveyShaderCompiler();
        final MinecraftSurveyFrameTransform transform = new MinecraftSurveyFrameTransform();
        final float[] matrix = new float[SurveyGpuWirePlan.MATRIX_ELEMENTS];
        boolean retiring;
        boolean reported;
        boolean retirementFailed;

        Session(SurveyRenderScope scope) {
            this.scope = scope;
        }

        void draw(LevelRenderState state, SurveyFrameMailbox.Key key, RenderTarget target, int[] source, int count) {
            if (count == 0 || !MinecraftSurveySnapshots.isCurrent(state, key)) {
                return;
            }
            var camera = state.cameraRenderState;
            var anchor = new BlockPoint(source[0], source[1], source[2]);
            if (transform.compose(camera, anchor, matrix).isErr()) {
                return;
            }
            var generation = MinecraftSurveyShaderReload.generation();
            if (generation == null) {
                compiler.retire();
                compiler.poll(device);
                return;
            }
            var compiled = compiler.prepare(pipeline, device);
            if (generation != MinecraftSurveyShaderReload.generation()
                    || !MinecraftSurveySnapshots.isCurrent(state, key)) {
                return;
            }
            compiled.inspect(value -> {
                var color = target.getColorTextureView();
                var depth = target.getDepthTextureView();
                if (value.isClosed() || !MinecraftSurveySnapshots.isCurrent(state, key)
                        || generation != MinecraftSurveyShaderReload.generation()
                        || color != scope.colorView() || depth != scope.depthView()
                        || target.width != scope.width() || target.height != scope.height()) {
                    return;
                }
                device.draw(source, count, anchor, ALL, matrix, pipeline, value,
                        encoder -> encoder.createRenderPass(() -> PASS, color,
                                Optional.empty(), depth, OptionalDouble.empty()))
                        .ok().inspect(packed -> {
                            if (!reported && packed > 0) {
                                reported = true;
                                reportBudget("Experimental survey draw queued: instances=" + packed);
                            }
                        });
            });
        }

        boolean retireAndPoll() {
            retiring = true;
            if (retirementFailed) {
                return false;
            }
            // Poll the device exactly once per boundary. Only a proven release
            // allows closing a compiled pipeline or publishing a replacement.
            try {
                compiler.retire();
                device.retire();
                boolean deviceDone = device.poll();
                boolean pipelineDone = compiler.pollAfterDevice(deviceDone);
                if (deviceDone && pipelineDone) {
                    if (reported) {
                        reportBudget("Experimental survey resources retired");
                    }
                    return true;
                }
                return false;
            } catch (RuntimeException | Error failure) {
                retirementFailed = true;
                throw failure;
            }
        }
    }

    /** LevelRenderer.render RETURN, after frame graph execution and outside its passes. */
    public static void afterWorld(LevelRenderState state, RenderTarget target) {
        if (!ENABLED) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        worldSeen = true;
        try {
            var key = MinecraftSurveySnapshots.key(state);
            if (disabled || key == null || !compatible(target)) {
                retireActive();
                return;
            }
            var requested = new SurveyRenderScope(key.connection(), key.world(), target,
                    target.getColorTextureView(), target.getDepthTextureView(), target.width, target.height);
            if (active != null && (active.retiring || !active.scope.matches(requested))) {
                retireActive();
                if (active != null) {
                    return;
                }
            }
            MinecraftSurveySnapshots.consume(state, key, (source, count) -> {
                if (count == 0) {
                    retireActive();
                    return;
                }
                if (active == null) {
                    active = new Session(requested);
                }
                active.draw(state, key, target, source, count);
            });
        } catch (RuntimeException failure) {
            disable(failure);
        }
    }

    private static boolean compatible(RenderTarget target) {
        return target != null && target.width > 0 && target.height > 0
                && target.getColorTexture() != null && target.getDepthTexture() != null
                && target.getColorTextureView() != null && target.getDepthTextureView() != null
                && target.getColorTexture().getFormat() == GpuFormat.RGBA8_UNORM
                && target.getDepthTexture().getFormat() == GpuFormat.D32_FLOAT;
    }

    /** Menu frames and subsequent safe GUI boundaries drain abandoned resources. */
    public static void beforeGui() {
        if (!ENABLED) {
            return;
        }
        boolean seen = worldSeen;
        worldSeen = false;
        if (!seen || disabled || (active != null && active.retiring)) {
            retire();
        }
    }

    public static void retire() {
        if (!ENABLED || active == null) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        try {
            retireActive();
        } catch (RuntimeException failure) {
            disable(failure);
        }
    }

    private static void retireActive() {
        if (active != null && active.retireAndPoll()) {
            active = null;
        }
    }

    private static void reportBudget(String message) {
        LOGGER.log(LogLevel.INFO, () -> {
            var budget = MinecraftSurveyDeviceBuffer.budgetSnapshot();
            String evidence = message + " [LRMS reservedBytes=" + budget.reservedBytes()
                    + ", peakBytes=" + budget.peakBytes()
                    + ", activeReservations=" + budget.activeReservations() + "]";
            return new LogEvent(CATEGORY, evidence, Map.of(
                    "reservedBytes", Long.toString(budget.reservedBytes()),
                    "peakBytes", Long.toString(budget.peakBytes()),
                    "activeReservations", Long.toString(budget.activeReservations())), none(), none());
        });
    }

    private static void disable(RuntimeException failure) {
        if (!disabled) {
            disabled = true;
            LOGGER.log(LogLevel.WARN, () -> new LogEvent(CATEGORY,
                    "Experimental survey GPU path disabled; keeping Gizmos",
                    Map.of(), none(), some(failure)));
        }
        // Never retry an uncertain release or discard the charged owner.
    }
}
