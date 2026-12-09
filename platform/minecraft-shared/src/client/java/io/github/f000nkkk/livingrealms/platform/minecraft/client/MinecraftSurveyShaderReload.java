package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;

/** Resource apply observation; no device work occurs in reload callbacks. */
public final class MinecraftSurveyShaderReload {
    private static final boolean ENABLED = ExperimentalFeatures.surveyGpuEnabled();
    private static volatile Object generation;

    private MinecraftSurveyShaderReload() {}

    public static void begin() {
        generation = null;
    }

    public static void complete() {
        if (ENABLED) {
            generation = new Object();
        }
    }

    public static Object generation() {
        return generation;
    }
}
