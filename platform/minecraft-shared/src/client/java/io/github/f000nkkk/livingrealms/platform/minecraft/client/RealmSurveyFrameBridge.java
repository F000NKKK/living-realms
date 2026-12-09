package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.Consumer;

import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;

import static java.util.Objects.requireNonNull;

/**
 * Thread-local handoff from tick preparation to same-thread frame extraction.
 * If the optional hook is absent or on another thread, tick submission remains active.
 */
public final class RealmSurveyFrameBridge {

    private record Source(Object connection, Object world, Consumer<Frustum> emit) {}

    private static final class State {
        private boolean observed;
        private Source source;
    }

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

    private RealmSurveyFrameBridge() {}

    /** A successfully observed hook is required before switching away from tick submission. */
    static boolean publish(Minecraft client, Consumer<Frustum> emit) {
        requireNonNull(emit);
        var state = STATE.get();
        var listener = client.getConnection();
        if (!state.observed || listener == null || client.level == null) {
            state.source = null;
            return false;
        }
        state.source = new Source(listener.getConnection(), client.level, emit);
        return true;
    }

    static void clear() {
        STATE.get().source = null;
    }

    /** Called immediately before the current frame drains its main-thread gizmo collector. */
    public static void extract(LevelExtractor extractor, Camera camera) {
        var state = STATE.get();
        state.observed = true;
        var source = state.source;
        if (source == null) {
            return;
        }
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (listener == null || listener.getConnection() != source.connection()
                || client.level == null || client.level != source.world()
                || client.player == null || !RealmWandItem.holdingWand(client.player)) {
            state.source = null;
            return;
        }
        // Debug-captured or panoramic camera volumes need conservative fallback.
        var frustum = camera.getCapturedFrustum() == null && !camera.isPanoramicMode()
                ? camera.getCullFrustum() : null;
        try (var ignored = extractor.collectPerFrameMainThreadGizmos()) {
            source.emit().accept(frustum);
        }
    }
}
