package io.github.f000nkkk.livingrealms.platform.minecraft.client.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftBackdropFrame;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.MinecraftSurveyShaderReload;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftBackdropReload;
import net.minecraft.client.renderer.ShaderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe Minecraft 26.3 shader application without retaining the private pending-results type. */
@Mixin(ShaderManager.class)
abstract class ShaderManagerMixin {
    @Inject(method = "apply", at = @At("HEAD"), require = 0)
    private void livingrealms$beginShaderApply(CallbackInfo ci) {
        MinecraftSurveyShaderReload.begin();
        if (MinecraftBackdropFrame.ENABLED) {
            MinecraftBackdropReload.begin();
        }
    }

    @Inject(method = "apply", at = @At("RETURN"), require = 0)
    private void livingrealms$completeShaderApply(CallbackInfo ci) {
        MinecraftSurveyShaderReload.complete();
        if (MinecraftBackdropFrame.ENABLED) {
            MinecraftBackdropReload.complete();
        }
    }
}
