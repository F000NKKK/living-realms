package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuBatchEncoder;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuWirePlan;
import net.minecraft.resources.Identifier;

/**
 * Experimental opaque wireframe pipeline. Not registered or invoked by gameplay.
 * Caller must provide a compatible RGBA8/depth pass and keep both device bytes
 * and matrix bytes alive until the submission fence completes. No fill/OIT parity.
 */
final class MinecraftSurveyWirePipeline {

    private static final Identifier LOCATION = Identifier.fromNamespaceAndPath(
            LivingRealmsCore.MOD_ID, "pipeline/survey_wire");
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath(
            LivingRealmsCore.MOD_ID, "core/survey_wire");

    private final RenderPipeline pipeline;

    MinecraftSurveyWirePipeline(CompareOp depthComparison) {
        RenderSystem.assertOnRenderThread();
        var format = VertexFormat.builder(SurveyGpuWirePlan.INSTANCE_STEP_RATE)
                .addAttribute(SurveyGpuWirePlan.POSITION_ATTRIBUTE, GpuFormat.RGB32_FLOAT)
                .addAttribute(SurveyGpuWirePlan.COLOR_ATTRIBUTE, GpuFormat.RGBA8_UNORM)
                .build();
        if (format.getVertexSize() != SurveyGpuBatchEncoder.STRIDE_BYTES
                || format.getElement(SurveyGpuWirePlan.COLOR_ATTRIBUTE).offset() != SurveyGpuBatchEncoder.COLOR_OFFSET
                || format.getStepRate() != SurveyGpuWirePlan.INSTANCE_STEP_RATE) {
            throw new IllegalStateException("Survey instance vertex layout differs from staging layout");
        }
        pipeline = RenderPipeline.builder()
                .withLocation(LOCATION)
                .withVertexShader(SHADER)
                .withFragmentShader(SHADER)
                .withVertexBinding(SurveyGpuWirePlan.INSTANCE_BINDING, format)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(new DepthStencilState(depthComparison, false))
                .withCull(false)
                .withPrimitiveTopology(PrimitiveTopology.DEBUG_LINES)
                .withPushConstantSize(SurveyGpuWirePlan.MATRIX_BYTES)
                .build();
    }

    /** Pipeline description for compilation by the render owner. */
    RenderPipeline description() {
        return pipeline;
    }

    /** Draw with a compiled pipeline from this description; caller owns its lifetime. */
    void draw(RenderPass pass, CompiledRenderPipeline compiled, GpuBuffer instances, int count, ByteBuffer matrix) {
        RenderSystem.assertOnRenderThread();
        int bytes = SurveyGpuWirePlan.instanceBytes(count).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.name());
        });
        if (count == 0) {
            return;
        }
        if (matrix.remaining() != SurveyGpuWirePlan.MATRIX_BYTES) {
            throw new IllegalArgumentException("Invalid survey transform length");
        }
        pass.setPipeline(java.util.Objects.requireNonNull(compiled));
        pass.setVertexBuffer(SurveyGpuWirePlan.INSTANCE_BINDING, new GpuBufferSlice(instances, 0, bytes));
        pass.pushConstants(matrix);
        pass.draw(SurveyGpuWirePlan.VERTICES_PER_INSTANCE, count, 0, 0);
    }
}
