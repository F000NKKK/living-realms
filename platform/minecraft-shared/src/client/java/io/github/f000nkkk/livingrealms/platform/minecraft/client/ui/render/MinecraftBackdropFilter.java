package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import java.util.Set;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.resource.ResourceDescriptor;
import com.mojang.blaze3d.resource.ResourceHandle;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropTargets;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;

/** Executes two color-only post passes on LRMS-owned external targets, never on minecraft:main. */
final class MinecraftBackdropFilter {
    private static final Identifier CHAIN = id("backdrop_blur");
    private static final Identifier SCENE = id("backdrop_scene");
    private static final Identifier HORIZONTAL = id("backdrop_horizontal");
    private static final Identifier VERTICAL = id("backdrop_vertical");
    private static final Set<Identifier> EXTERNAL = Set.of(SCENE, HORIZONTAL, VERTICAL);

    // No implicit transient targets. The chain is authored with external attachments only.
    // A replacement resource pack must also be validated before enabling the live feature.
    private static final GraphicsResourceAllocator EXTERNAL_ONLY = new GraphicsResourceAllocator() {
        @Override
        public <T> T acquire(ResourceDescriptor<T> descriptor) {
            throw new IllegalStateException("Backdrop chain requested an unbudgeted transient target");
        }

        @Override
        public <T> void release(ResourceDescriptor<T> descriptor, T resource) {
            throw new IllegalStateException("Backdrop chain released an unbudgeted transient target");
        }
    };

    private MinecraftBackdropFilter() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, path);
    }

    /** Borrow from the current shader-manager cache, never retain a chain across resource reloads. */
    static PostChain resolve(ShaderManager shaders) {
        return shaders.getPostChain(CHAIN, EXTERNAL);
    }

    static void apply(PostChain chain, UiBackdropTargets.Targets<MinecraftBackdropCapture.Surface> targets) {
        var frame = new FrameGraphBuilder();
        var bundle = new Bundle(frame, targets);
        var plan = targets.plan();
        chain.addToFrame(frame, plan.width(), plan.height(), bundle);
        frame.execute(EXTERNAL_ONLY);
    }

    /** Fixed target vocabulary: no extra map, no access to the active scene framebuffer. */
    private static final class Bundle implements PostChain.TargetBundle {
        private ResourceHandle<RenderTarget> scene;
        private ResourceHandle<RenderTarget> horizontal;
        private ResourceHandle<RenderTarget> vertical;

        private Bundle(FrameGraphBuilder frame, UiBackdropTargets.Targets<MinecraftBackdropCapture.Surface> targets) {
            scene = frame.importExternal(SCENE.toString(), targets.scene());
            horizontal = frame.importExternal(HORIZONTAL.toString(), targets.horizontal());
            vertical = frame.importExternal(VERTICAL.toString(), targets.vertical());
        }

        @Override
        public ResourceHandle<RenderTarget> get(Identifier id) {
            if (SCENE.equals(id)) {
                return scene;
            }
            if (HORIZONTAL.equals(id)) {
                return horizontal;
            }
            if (VERTICAL.equals(id)) {
                return vertical;
            }
            return null;
        }

        @Override
        public void replace(Identifier id, ResourceHandle<RenderTarget> handle) {
            if (SCENE.equals(id)) {
                scene = handle;
            } else if (HORIZONTAL.equals(id)) {
                horizontal = handle;
            } else if (VERTICAL.equals(id)) {
                vertical = handle;
            } else {
                throw new IllegalArgumentException("Unrecognized backdrop target: " + id);
            }
        }
    }
}
