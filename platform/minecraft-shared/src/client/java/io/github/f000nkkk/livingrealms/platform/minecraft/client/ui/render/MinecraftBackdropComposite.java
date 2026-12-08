package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropRegion;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;

import static java.util.Objects.requireNonNull;

/**
 * Deferred textured quads using a borrowed filtered texture/sampler.
 * Caller must submit before panel tint/text, and retain the texture until GUI consumption.
 * No GL calls or GPU allocation during GUI extraction.
 */
final class MinecraftBackdropComposite {
    private MinecraftBackdropComposite() {}

    static void submit(GuiRenderState state, TextureSetup texture, int x, int y, int width, int height,
            int radius, int alpha, int viewportWidth, int viewportHeight, boolean flipV) {
        requireNonNull(state);
        requireNonNull(texture);
        var identity = new Matrix3x2f();
        UiBackdropRegion.emit(x,y,width,height,radius,alpha,viewportWidth,viewportHeight,flipV,
                (l,t,r,b,u0,u1,v0,v1,color) -> state.addGuiElement(new BlitRenderState(
                        RenderPipelines.GUI_TEXTURED, texture, identity, l,t,r,b,u0,u1,v0,v1,color,
                        null, new ScreenRectangle(l,t,r-l,b-t))));
    }
}
