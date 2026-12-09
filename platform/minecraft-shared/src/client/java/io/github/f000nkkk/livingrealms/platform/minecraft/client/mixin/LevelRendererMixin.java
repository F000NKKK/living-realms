package io.github.f000nkkk.livingrealms.platform.minecraft.client.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.MinecraftSurveyWorldFrame;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional shared client hook; standard Gizmos are never suppressed. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Shadow @Final private GameRenderer gameRenderer;
    @Shadow @Final private LevelRenderState levelRenderState;

    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void livingrealms$surveyAfterWorld(CallbackInfo ci) {
        if (MinecraftSurveyWorldFrame.ENABLED) {
            MinecraftSurveyWorldFrame.afterWorld(levelRenderState, gameRenderer.mainRenderTarget());
        }
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void livingrealms$retireSurvey(CallbackInfo ci) {
        MinecraftSurveyWorldFrame.retire();
    }
}
