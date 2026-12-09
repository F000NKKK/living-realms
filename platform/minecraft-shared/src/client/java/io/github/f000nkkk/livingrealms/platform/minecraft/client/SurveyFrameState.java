package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.platform.spatial.SurveyFrameMailbox;

/** Implemented by the LevelRenderState mixin; null means no admitted snapshot. */
public interface SurveyFrameState {
    SurveyFrameMailbox.Key livingrealms$surveyFrameKey();
    void livingrealms$surveyFrameKey(SurveyFrameMailbox.Key key);
}
