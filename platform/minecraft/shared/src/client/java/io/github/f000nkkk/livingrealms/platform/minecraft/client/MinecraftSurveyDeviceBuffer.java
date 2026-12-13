package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.Function;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuStaging;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuBatchEncoder;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuFrameUpload;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudgetSnapshot;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuDeviceBuffer;

/**
 * RenderPearl allocation/retirement adapter. Uses the shared frame encoder;
 * vanilla owns submission. All calls occur outside an active render pass.
 */
final class MinecraftSurveyDeviceBuffer {

    private static final String LABEL = "Living Realms survey instances";
    private static final long NON_BLOCKING = 0L;
    // A replacement owner cannot hide an uncertain generation behind a fresh budget.
    private static final MemoryBudget CLIENT_BUDGET = ProcessMemoryBudget.child((long) SurveyGpuDeviceBuffer.CAPACITY_BYTES + SurveyGpuStaging.FRAME_BYTES);
    private static final MemoryBudget DEVICE_BUDGET = CLIENT_BUDGET.child(SurveyGpuDeviceBuffer.CAPACITY_BYTES);
    private static final MemoryBudget STAGING_BUDGET = CLIENT_BUDGET.child(SurveyGpuStaging.FRAME_BYTES);

    private final SurveyGpuFrameUpload<GpuBuffer> owner;

    MinecraftSurveyDeviceBuffer() {
        RenderSystem.assertOnRenderThread();
        var device = new SurveyGpuDeviceBuffer<GpuBuffer>(DEVICE_BUDGET,
                bytes -> RenderSystem.getDevice().createBuffer(() -> LABEL,
                        GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, bytes),
                GpuBuffer::close, MinecraftSurveyDeviceBuffer::insertFence);
        owner = new SurveyGpuFrameUpload<>(STAGING_BUDGET, device, (handle, bytes) -> {
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            encoder.writeToBuffer(new GpuBufferSlice(handle, 0, bytes.remaining()), bytes);
        });
    }

    /** Upload only, on the shared encoder. Vanilla owns frame submission. */
    Result<Integer, SurveyGpuFrameUpload.Failure> upload(int[] source, int count, BlockPoint anchor,
            SurveyGpuBatchEncoder.Visibility visibility) {
        RenderSystem.assertOnRenderThread();
        return owner.submit(source, count, anchor, visibility);
    }

    /**
     * The supplied pass factory must open a compatible pass on this encoder.
     * Caller retains the compiled pipeline; vanilla owns its external attachments.
     * Pass closure precedes fence insertion; never submit the shared encoder here.
     */
    Result<Integer, SurveyGpuFrameUpload.Failure> draw(int[] source, int count, BlockPoint anchor,
            SurveyGpuBatchEncoder.Visibility visibility, float[] columnMajor,
            MinecraftSurveyWirePipeline pipeline, CompiledRenderPipeline compiled,
            Function<CommandEncoder, RenderPass> openPass) {
        RenderSystem.assertOnRenderThread();
        java.util.Objects.requireNonNull(pipeline);
        java.util.Objects.requireNonNull(compiled);
        java.util.Objects.requireNonNull(openPass);
        return owner.submitDraw(source, count, anchor, visibility, columnMajor,
                (handle, bytes, packed, matrix) -> {
                    var encoder = RenderSystem.getDevice().createCommandEncoder();
                    encoder.writeToBuffer(new GpuBufferSlice(handle, 0, bytes.remaining()), bytes);
                    try (var pass = openPass.apply(encoder)) {
                        pipeline.draw(pass, compiled, handle, packed, matrix);
                    }
                });
    }

    /** Logical device/staging budget, not physical driver memory. */
    static MemoryBudgetSnapshot budgetSnapshot() {
        return CLIENT_BUDGET.snapshot();
    }

    void retire() {
        RenderSystem.assertOnRenderThread();
        owner.retire();
    }

    boolean poll() {
        RenderSystem.assertOnRenderThread();
        return owner.poll();
    }

    SurveyGpuDeviceBuffer.State state() {
        RenderSystem.assertOnRenderThread();
        return owner.state();
    }

    private static SurveyGpuDeviceBuffer.Fence insertFence() {
        // Append a fence to the shared encoder after the last copy/draw. Vanilla submits it.
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        var fence = encoder.createFence();
        return new SurveyGpuDeviceBuffer.Fence() {
            @Override public boolean completed() {
                return fence.awaitCompletion(NON_BLOCKING);
            }

            @Override public void close() {
                fence.close();
            }
        };
    }
}
