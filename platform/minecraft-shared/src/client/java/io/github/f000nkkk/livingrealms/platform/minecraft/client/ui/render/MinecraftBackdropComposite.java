package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiCornerCoverage;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropProjectedRegion;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropOptions;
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
    private static final int TRANSPARENT = 0;
    private MinecraftBackdropComposite() {}

    static void request(GuiGraphicsExtractor graphics, GuiRenderState state, int x, int y, int width, int height,
            int alpha) {
        requireNonNull(graphics);
        requireNonNull(state);
        // Snapshot the stack before the caller restores it. Only panel call sites outside
        // nested scissors are admitted; the viewport scissor is in screen coordinates.
        var pose = new Matrix3x2f(graphics.pose());
        if (!UiBackdropProjectedRegion.supported(pose.m00(), pose.m01(), pose.m10(), pose.m11(),
                pose.m20(), pose.m21())) {
            return;
        }
        int viewportWidth = graphics.guiWidth();
        int viewportHeight = graphics.guiHeight();
        var scissor = new ScreenRectangle(0, 0, viewportWidth, viewportHeight);
        UiBackdropProjectedRegion.emit(x, y, width, height, UiCornerCoverage.MAX_RADIUS, alpha,
                viewportWidth, viewportHeight, pose.m00(), pose.m20(), pose.m21(),
                (l,t,r,b,bl,bt,br,bb,u0,u1,v0,v1,color) -> state.addGuiElement(
                        new Quad(pose,l,t,r,b,u0,u1,v0,v1,color,scissor,
                                new ScreenRectangle(bl,bt,br-bl,bb-bt))));
    }

    /** Changes only the draw delegate before GuiRenderer.prepare sorts and builds meshes. */
    static final class Quad implements GuiElementRenderState {
        private final Matrix3x2f pose;
        private final int left, top, right, bottom, color;
        private final float u0, u1, v0, v1;
        private final ScreenRectangle bounds;
        private final ScreenRectangle scissor;
        private final GuiElementRenderState fallback;
        private GuiElementRenderState delegate;

        Quad(Matrix3x2f pose, int left, int top, int right, int bottom,
                float u0, float u1, float v0, float v1, int color,
                ScreenRectangle scissor, ScreenRectangle bounds) {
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
            this.bounds = bounds;
            this.scissor = scissor;
            fallback = new ColoredRectangleRenderState(RenderPipelines.GUI, TextureSetup.noTexture(), pose,
                    left, top, right, bottom, TRANSPARENT, TRANSPARENT, scissor, bounds);
            delegate = fallback;
        }

        void reset() {
            delegate = fallback;
        }

        void bind(TextureSetup texture, UiBackdropOptions options) {
            delegate = new BlitRenderState(RenderPipelines.GUI_TEXTURED, texture, pose,
                    left,top,right,bottom,u0,u1,options.textureV(v0),options.textureV(v1),color,scissor,bounds);
        }

        @Override public RenderPipeline pipeline() { return delegate.pipeline(); }
        @Override public TextureSetup textureSetup() { return delegate.textureSetup(); }
        @Override public void buildVertices(VertexConsumer consumer) { delegate.buildVertices(consumer); }
        @Override public ScreenRectangle scissorArea() { return scissor; }
        @Override public ScreenRectangle bounds() { return bounds; }
    }
}
