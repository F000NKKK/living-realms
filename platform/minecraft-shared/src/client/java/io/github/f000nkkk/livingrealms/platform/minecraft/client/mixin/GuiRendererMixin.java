package io.github.f000nkkk.livingrealms.platform.minecraft.client.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftBackdropFrame;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client-only bridge. GPU resources are allocated only for visible eligible panels. */
@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
    @Shadow @Final private GuiRenderState renderState;
    @Unique private MinecraftBackdropFrame livingrealms$backdrop;

    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void livingrealms$prepareBackdrop(CallbackInfo ci) {
        if (MinecraftBackdropFrame.ENABLED) {
            if (livingrealms$backdrop == null) {
                livingrealms$backdrop = new MinecraftBackdropFrame();
            }
            livingrealms$backdrop.prepare(renderState);
        }
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void livingrealms$closeBackdrop(CallbackInfo ci) {
        if (livingrealms$backdrop != null) {
            livingrealms$backdrop.close();
            livingrealms$backdrop = null;
        }
    }
}
