package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One feature session's snapshot and request state; access only on the client thread. */
public final class ClientUiSession<A extends UiAction, C, S extends UiState<A, C>> {

    private Option<S> state = none();
    private boolean awaitingState;

    /** Ordered play-channel delivery; duplicate tickets cannot re-enable submitted actions. */
    public void accept(S next, C context, boolean eligible) {
        requireNonNull(next);
        requireNonNull(context);
        if (!eligible || !next.context().equals(context)) {
            clear();
            return;
        }
        if (state.filter(current -> current.ticket().equals(next.ticket())).isSome()) {
            return;
        }
        state = some(next);
        awaitingState = false;
    }

    /** Called on context changes and before screen interaction. */
    public void validateContext(C context, boolean eligible) {
        requireNonNull(context);
        if (!eligible || state.filter(current -> !current.context().equals(context)).isSome()) {
            clear();
        }
    }

    public Option<S> state() {
        return state;
    }

    public boolean awaitingState() {
        return awaitingState;
    }

    /** A locally allowed action spends the ticket before transport; server authorization remains mandatory. */
    public Option<UiRequest<A>> takeRequest(A action) {
        requireNonNull(action);
        if (awaitingState) {
            return none();
        }
        Option<UiRequest<A>> request = state.filter(current -> current.availableActions().contains(action))
                .map(current -> new UiRequest<>(current.ticket(), action));
        awaitingState = request.isSome();
        return request;
    }

    /**
     * Submit once through an injected feature transport. False means no request was accepted
     * by that transport. A refusal or exception invalidates the snapshot; never retry the ticket.
     */
    public boolean submit(A action, Predicate<UiRequest<A>> sender) {
        requireNonNull(sender);
        return takeRequest(action).match(request -> {
            boolean sent = false;
            try {
                sent = sender.test(request);
                return sent;
            } finally {
                if (!sent) {
                    clear();
                }
            }
        }, () -> false);
    }

    /** Also used on disconnect, screen close or transport failure; never retry a spent ticket. */
    public void clear() {
        state = none();
        awaitingState = false;
    }
}
