package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.UUID;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.UiState;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Client-thread screen projection cache. The feature owns authoritative state and actual screen lifetime. */
public final class UiScreenSession<A extends UiAction, C, S extends UiState<A, C>> {

    public record View<A extends UiAction>(UUID ticket, int viewportWidth, int viewportHeight,
            UiActionGrid<A> input) {}

    private boolean open;
    private Option<View<A>> view = none();

    public void open() {
        discard();
        open = true;
    }

    public boolean isOpen() {
        return open;
    }

    public void close() {
        discard();
        open = false;
    }

    /**
     * Rebuild only for a new ticket or viewport. Old input is permanently disabled by this session.
     * The factory must project exactly the supplied snapshot into the supplied viewport.
     */
    public Option<View<A>> synchronize(Option<S> snapshot, int width, int height, boolean enabled,
            Function<S, UiActionGrid<A>> factory) {
        requireNonNull(snapshot);
        requireNonNull(factory);
        if (width <= 0 || height < 0) {
            throw new IllegalArgumentException("Invalid screen viewport");
        }
        if (!open || snapshot.isNone()) {
            discard();
            return none();
        }
        return snapshot.map(state -> {
            var current = view.filter(value -> value.ticket().equals(state.ticket())
                    && value.viewportWidth() == width && value.viewportHeight() == height)
                    .unwrapOrElse(() -> {
                        discard();
                        var next = new View<>(state.ticket(), width, height,
                                requireNonNull(factory.apply(state)));
                        view = some(next);
                        return next;
                    });
            current.input().setEnabled(enabled);
            return current;
        });
    }

    /** Immediately cancel captured input while waiting for the next authoritative snapshot. */
    public void suspendInput() {
        view.inspect(value -> value.input().setEnabled(false));
    }

    private void discard() {
        suspendInput();
        view = none();
    }
}
