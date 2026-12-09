package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.Consumer;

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

    private static final ThreadLocal<SurveyFrameHandoff<Consumer<Frustum>>> STATE =
            ThreadLocal.withInitial(SurveyFrameHandoff::new);

    private RealmSurveyFrameBridge() {}

    static boolean publish(Minecraft client, Consumer<Frustum> emit) {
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
    }

    static void clear() {
        STATE.get().reset();
    }

    /** Called immediately before the current frame drains its main-thread gizmo collector. */
    public static void extract(LevelExtractor extractor, Camera camera) {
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
            source.inspect(emit -> emit.accept(frustum));
        }
    }
}
