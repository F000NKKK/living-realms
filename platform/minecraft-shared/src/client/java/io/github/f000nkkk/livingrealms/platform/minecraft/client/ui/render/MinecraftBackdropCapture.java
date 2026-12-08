package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.GpuFormat;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.client.renderer.PostChain;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropPlan;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropTargets;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Render-stage scene capture primitive. Construct, capture and close only on the render thread,
 * outside an active render pass. Not registered from GUI extraction.
 */
final class MinecraftBackdropCapture implements AutoCloseable {
    private static final String LABEL = "Living Realms backdrop";

    static final class Surface extends RenderTarget implements AutoCloseable {
        private Surface(int width, int height) {
            super(LABEL, GpuFormat.RGBA8_UNORM, null);
            try {
                createBuffers(width, height);
            } catch (RuntimeException | Error failure) {
                try {
                    destroyBuffers();
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        }

        @Override
        public void close() {
            destroyBuffers();
        }
    }

    private final UiBackdropTargets<Surface> targets;

    MinecraftBackdropCapture(MemoryBudget clientRenderBudget) {
        targets = new UiBackdropTargets<>(clientRenderBudget.child(UiBackdropPlan.MAX_BYTES), Surface::new);
    }

    /** Plan must match the borrowed, completed RGBA8 source. Never sample the active draw target. */
    Result<UiBackdropTargets.Targets<Surface>, MemoryError> capture(RenderTarget source, UiBackdropPlan plan) {
        if (source.width != plan.width() || source.height != plan.height()) {
            throw new IllegalArgumentException("Backdrop source dimensions changed");
        }
        return targets.prepare(plan).inspect(value -> value.scene().copyColorFrom(source));
    }

    /**
     * Produce a borrowed filtered texture, not a change to the scene target.
     * The render owner supplies a validated chain and consumes the texture before retirement.
     */
    Result<Option<Surface>, MemoryError> filter(RenderTarget source, UiBackdropPlan plan, PostChain chain) {
        requireNonNull(chain);
        return capture(source, plan).map(value -> {
            MinecraftBackdropFilter.apply(chain, value);
            return some(value.vertical());
        });
    }

    @Override
    public void close() {
        targets.close();
    }
}
