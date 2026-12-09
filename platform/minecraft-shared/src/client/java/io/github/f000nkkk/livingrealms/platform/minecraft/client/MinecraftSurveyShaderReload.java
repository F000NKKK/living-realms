package io.github.f000nkkk.livingrealms.platform.minecraft.client;

/** Resource apply observation; no device work occurs in reload callbacks. */
public final class MinecraftSurveyShaderReload {
    private static volatile Object generation;

    private MinecraftSurveyShaderReload() {}

    public static void begin() {
        generation = null;
    }

    public static void complete() {
        generation = new Object();
    }

    public static Object generation() {
        return generation;
    }
}
