package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiCornerCoverage;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropRegion;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;

import static java.util.Objects.requireNonNull;

/** Frame-owned GUI markers: extraction has no texture reference or GPU work. */
final class MinecraftBackdropComposite {
    private static final int MAX_ALPHA = 255;
    private static final int TRANSPARENT = 0;
    private MinecraftBackdropComposite() {}

    static void request(GuiGraphicsExtractor graphics, GuiRenderState state, int x, int y, int width, int height) {
        requireNonNull(graphics);
        requireNonNull(state);
        // Initial integration intentionally accepts only untransformed Advanced UI panels.
        // Screen panels call this outside any scissor. Scaled HUD is not opted in.
        var identity = new Matrix3x2f();
        if (!graphics.pose().equals(identity)) {
            return;
        }
        UiBackdropRegion.emit(x, y, width, height, UiCornerCoverage.MAX_RADIUS, MAX_ALPHA,
                graphics.guiWidth(), graphics.guiHeight(), false,
                (l,t,r,b,u0,u1,v0,v1,color) -> state.addGuiElement(
                        new Quad(identity,l,t,r,b,u0,u1,v0,v1,color)));
    }

    /** Changes only the draw delegate before GuiRenderer.prepare sorts and builds meshes. */
    static final class Quad implements GuiElementRenderState {
        private final Matrix3x2f pose;
        private final int left, top, right, bottom, color;
        private final float u0, u1, v0, v1;
        private final ScreenRectangle bounds;
        private final GuiElementRenderState fallback;
        private GuiElementRenderState delegate;

        Quad(Matrix3x2f pose, int left, int top, int right, int bottom,
                float u0, float u1, float v0, float v1, int color) {
            this.pose = pose;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.u0 = u0;
            this.u1 = u1;
            this.v0 = v0;
            this.v1 = v1;
            this.color = color;
            bounds = new ScreenRectangle(left, top, right-left, bottom-top);
            fallback = new ColoredRectangleRenderState(RenderPipelines.GUI, TextureSetup.noTexture(), pose,
                    left, top, right, bottom, TRANSPARENT, TRANSPARENT, null, bounds);
            delegate = fallback;
        }

        void reset() {
            delegate = fallback;
        }

        void bind(TextureSetup texture, boolean flipV) {
            delegate = new BlitRenderState(RenderPipelines.GUI_TEXTURED, texture, pose,
                    left,top,right,bottom,u0,u1,flipV ? 1f-v0 : v0,flipV ? 1f-v1 : v1,color,null,bounds);
        }

        @Override public RenderPipeline pipeline() { return delegate.pipeline(); }
        @Override public TextureSetup textureSetup() { return delegate.textureSetup(); }
        @Override public void buildVertices(VertexConsumer consumer) { delegate.buildVertices(consumer); }
        @Override public ScreenRectangle scissorArea() { return null; }
        @Override public ScreenRectangle bounds() { return bounds; }
    }
}
