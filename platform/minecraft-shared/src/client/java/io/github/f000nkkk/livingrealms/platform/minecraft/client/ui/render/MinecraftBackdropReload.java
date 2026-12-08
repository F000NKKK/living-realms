package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

/** Shader apply boundary. No GPU work or resource ownership on the reload callback. */
public final class MinecraftBackdropReload {
    private static volatile Object generation;

    private MinecraftBackdropReload() {}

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
