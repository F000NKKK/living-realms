package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuBatchEncoder;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuFrameUpload;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuDeviceBuffer;

/**
 * RenderPearl allocation/retirement adapter. Not yet registered with a live render pass.
 * Future caller must order all GPU references before retire and poll outside render passes.
 */
final class MinecraftSurveyDeviceBuffer {

    private static final String LABEL = "Living Realms survey instances";
    private static final long NON_BLOCKING = 0L;
    // A replacement owner cannot hide an uncertain generation behind a fresh budget.
    private static final MemoryBudget CLIENT_BUDGET = new MemoryBudget(2L * SurveyGpuDeviceBuffer.CAPACITY_BYTES);
    private static final MemoryBudget DEVICE_BUDGET = CLIENT_BUDGET.child(SurveyGpuDeviceBuffer.CAPACITY_BYTES);
    private static final MemoryBudget STAGING_BUDGET = CLIENT_BUDGET.child(SurveyGpuDeviceBuffer.CAPACITY_BYTES);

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

    /** Upload only; no live renderer or draw is registered yet. */
    Result<Integer, SurveyGpuFrameUpload.Failure> upload(int[] source, int count, BlockPoint anchor,
            SurveyGpuBatchEncoder.Visibility visibility) {
        RenderSystem.assertOnRenderThread();
        return owner.submit(source, count, anchor, visibility);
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
        // RenderPearl device supplies its command encoder; fence after the queued write.
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        var fence = encoder.createFence();
        encoder.submit();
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
