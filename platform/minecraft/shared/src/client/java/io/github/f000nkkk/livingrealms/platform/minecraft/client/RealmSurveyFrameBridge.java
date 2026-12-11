package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import net.minecraft.client.renderer.state.level.LevelRenderState;

import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyFrameHandoff;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;

import static java.util.Objects.requireNonNull;

/**
 * Thread-local handoff from tick preparation to same-thread frame extraction.
 * Unobserved or expired frame hooks retain the per-tick fallback.
 */
public final class RealmSurveyFrameBridge {

    @FunctionalInterface
    interface FrameSource {
        void emit(Frustum frustum, LevelRenderState renderState, Object connection, Object world);
    }

    private static final ThreadLocal<SurveyFrameHandoff<FrameSource>> STATE =
            ThreadLocal.withInitial(SurveyFrameHandoff::new);

    private RealmSurveyFrameBridge() {}

    static boolean publish(Minecraft client, FrameSource emit) {
        requireNonNull(emit);
        var state = STATE.get();
        var listener = client.getConnection();
        if (listener == null || client.level == null) {
            state.reset();
            return false;
        }
        return state.publish(listener.getConnection(), client.level, emit);
    }

    static void clearSource() {
        STATE.get().clearSource();
        MinecraftSurveySnapshots.invalidate();
    }

    static void clear() {
        STATE.get().reset();
        MinecraftSurveySnapshots.clear();
    }

    public static void begin(LevelRenderState renderState) {
        MinecraftSurveySnapshots.begin(renderState);
    }

    /** Called immediately before the current frame drains its main-thread gizmo collector. */
    public static void extract(LevelExtractor extractor, Camera camera, LevelRenderState renderState) {
        var state = STATE.get();
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (listener == null || client.level == null) {
            state.reset();
            return;
        }
        // Observe the actual live scope even before the first eligible survey.
        var source = state.observe(listener.getConnection(), client.level);
        if (client.player == null || client.player.isSpectator() || !RealmWandItem.holdingWand(client.player)
                || client.gui.screen() != null || client.gui.overlay() != null
                || !client.level.tickRateManager().runsNormally()) {
            state.clearSource();
            return;
        }
        if (source.isNone()) {
            return;
        }
        // Debug-captured or panoramic camera volumes need conservative fallback.
        var frustum = camera.getCapturedFrustum() == null && !camera.isPanoramicMode()
                ? camera.getCullFrustum() : null;
        try (var ignored = extractor.collectPerFrameMainThreadGizmos()) {
            source.inspect(emit -> emit.emit(frustum, renderState, listener.getConnection(), client.level));
        }
    }
}
