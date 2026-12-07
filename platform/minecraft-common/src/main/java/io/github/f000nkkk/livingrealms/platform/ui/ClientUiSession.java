package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.function.Predicate;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One feature session's snapshot and request state; access only on the client thread. */
public final class ClientUiSession<A extends UiAction, C, S extends UiState<A, C>> {

    private final int responseTimeoutTicks;
    private Option<S> state = none();
    private boolean awaitingState;
    private boolean timedOut;
    private int waitingTicks;

    public ClientUiSession(int responseTimeoutTicks) {
        if (responseTimeoutTicks <= 0) {
            throw new IllegalArgumentException("Invalid UI response timeout");
        }
        this.responseTimeoutTicks = responseTimeoutTicks;
    }

    /** Ordered play-channel delivery; duplicate tickets cannot re-enable submitted actions. */
    public void accept(S next, C context, boolean eligible) {
        requireNonNull(next);
        requireNonNull(context);
        if (!eligible || !next.context().equals(context)) {
            clear();
            return;
        }
        if (state.isSomeAnd(current -> current.ticket().equals(next.ticket()))) {
            return;
        }
        state = some(next);
        resetWaiting();
    }

    /** Called on context changes and before screen interaction. */
    public void validateContext(C context, boolean eligible) {
        requireNonNull(context);
        if (!eligible || state.isSomeAnd(current -> !current.context().equals(context))) {
            clear();
        }
    }

    public Option<S> state() {
        return timedOut ? none() : state;
    }

    public boolean awaitingState() {
        return awaitingState;
    }

    public boolean timedOut() {
        return timedOut;
    }

    /**
     * Advance exactly once per client tick, not once per input or render.
     * Keep the expired ticket internally so its duplicate cannot re-enable actions.
     * A fresh authoritative snapshot may recover the session; never resend an action.
     */
    public void advanceTick() {
        if (awaitingState && ++waitingTicks == responseTimeoutTicks) {
            awaitingState = false;
            timedOut = true;
        }
    }

    /** Hide the old ticket during read-only recovery, retaining it to reject duplicate delivery. */
    public void expireSnapshot() {
        awaitingState = false;
        timedOut = true;
        waitingTicks = 0;
    }

    /** A locally allowed action spends the ticket before transport; server authorization remains mandatory. */
    public Option<UiRequest<A>> takeRequest(A action) {
        requireNonNull(action);
        if (awaitingState || timedOut) {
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
                    expireSnapshot();
                }
            }
        }, () -> false);
    }

    /** Expected transport failure is data. Keep the spent ticket until a fresh snapshot or scope close. */
    public Result<Unit, UiError> submitResult(A action,
            Function<UiRequest<A>, Result<Unit, UiError>> sender) {
        requireNonNull(sender);
        return takeRequest(action).match(request -> {
            boolean sent = false;
            try {
                var outcome = requireNonNull(sender.apply(request));
                sent = outcome.isOk();
                return outcome;
            } finally {
                if (!sent) {
                    expireSnapshot();
                }
            }
        }, () -> err(UiError.REQUEST_UNAVAILABLE));
    }

    /** Also used on disconnect or screen close; never retry a spent ticket in the same scope. */
    public void clear() {
        state = none();
        resetWaiting();
    }

    private void resetWaiting() {
        awaitingState = false;
        timedOut = false;
        waitingTicks = 0;
    }
}
