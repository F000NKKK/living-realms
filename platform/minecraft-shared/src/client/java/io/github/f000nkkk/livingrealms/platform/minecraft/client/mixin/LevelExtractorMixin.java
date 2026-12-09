package io.github.f000nkkk.livingrealms.platform.minecraft.client.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmSurveyFrameBridge;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional vanilla 26.3 extraction hook; missing injection retains tick fallback. */
@Mixin(LevelExtractor.class)
abstract class LevelExtractorMixin {

    @Inject(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractGizmos()V"), require = 0)
    private void livingrealms$surveyFrame(DeltaTracker delta, Camera camera, float partialTicks, CallbackInfo ci) {
        RealmSurveyFrameBridge.extract((LevelExtractor) (Object) this, camera);
    }
}
