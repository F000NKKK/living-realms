package io.github.f000nkkk.livingrealms.platform.minecraft.client.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.SurveyFrameState;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyFrameMailbox;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LevelRenderState.class)
abstract class LevelRenderStateMixin implements SurveyFrameState {
    @Unique private volatile SurveyFrameMailbox.Key livingrealms$surveyKey;

    @Override public SurveyFrameMailbox.Key livingrealms$surveyFrameKey() {
        return livingrealms$surveyKey;
    }

    @Override public void livingrealms$surveyFrameKey(SurveyFrameMailbox.Key key) {
        livingrealms$surveyKey = key;
    }
}
