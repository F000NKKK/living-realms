package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One renderer-owned, lazily acquired backdrop frame; all access is on the render thread. */
public final class UiBackdropRendererSession<T> {
    private Option<T> frame = none();
    private boolean closed;

    public Option<T> acquire(Supplier<T> factory) {
        requireNonNull(factory);
        if (closed) {
            return none();
        }
        if (frame.isNone()) {
            frame = some(requireNonNull(factory.get()));
        }
        return frame;
    }

    /**
     * Revoke admission before calling foreign cleanup. Retain the single frame reference
     * for the renderer's remaining lifetime, including uncertain or failed retirement.
     * This never releases the LRMS charge itself or retries foreign cleanup.
     */
    public void close(Consumer<T> cleanup) {
        requireNonNull(cleanup);
        if (closed) {
            return;
        }
        closed = true;
        frame.inspect(cleanup);
    }
}
