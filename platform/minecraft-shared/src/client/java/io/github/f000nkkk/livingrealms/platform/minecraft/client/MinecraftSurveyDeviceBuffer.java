package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.Consumer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyGpuDeviceBuffer;

/**
 * RenderPearl allocation/retirement adapter. Not yet registered with a live render pass.
 * Future caller must order all GPU references before retire and poll outside render passes.
 */
final class MinecraftSurveyDeviceBuffer {

    private static final String LABEL = "Living Realms survey instances";
    private static final long NON_BLOCKING = 0L;
    // A replacement owner cannot hide an uncertain generation behind a fresh budget.
    private static final MemoryBudget CLIENT_BUDGET = new MemoryBudget(SurveyGpuDeviceBuffer.CAPACITY_BYTES);

    private final SurveyGpuDeviceBuffer<GpuBuffer> owner;

    MinecraftSurveyDeviceBuffer() {
        RenderSystem.assertOnRenderThread();
        owner = new SurveyGpuDeviceBuffer<>(CLIENT_BUDGET.child(SurveyGpuDeviceBuffer.CAPACITY_BYTES),
                bytes -> RenderSystem.getDevice().createBuffer(() -> LABEL,
                        GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, bytes),
                GpuBuffer::close, MinecraftSurveyDeviceBuffer::insertFence);
    }

    /** Synchronously submit all copies and draws, then fence; no bare device handle escape. */
    Result<Unit, SurveyGpuDeviceBuffer.Failure> submit(Consumer<GpuBuffer> commands) {
        RenderSystem.assertOnRenderThread();
        return owner.submit(commands);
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
        var fence = RenderSystem.getDevice().createCommandEncoder().createFence();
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
