package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One connection's UI snapshot and request state; access only on the client thread. */
public final class ClientRealmUi {

    private Option<RealmUiState> state = none();
    private boolean awaitingState;

    /** Ordered play-channel delivery; duplicate tickets cannot re-enable submitted actions. */
    public void accept(RealmUiState next, NamespacedId dimension, boolean holdingWand) {
        requireNonNull(next);
        requireNonNull(dimension);
        if (!holdingWand || !next.dimension().equals(dimension)) {
            clear();
            return;
        }
        if (state.filter(current -> current.ticket().equals(next.ticket())).isSome()) {
            return;
        }
        state = some(next);
        awaitingState = false;
    }

    /** Called on world/held-item changes and before screen interaction. */
    public void validateContext(NamespacedId dimension, boolean holdingWand) {
        requireNonNull(dimension);
        if (!holdingWand || state.filter(current -> !current.dimension().equals(dimension)).isSome()) {
            clear();
        }
    }

    public Option<RealmUiState> state() {
        return state;
    }

    public boolean awaitingState() {
        return awaitingState;
    }

    /** A locally allowed action spends the ticket before transport; server authorization remains mandatory. */
    public Option<RealmUiRequest> takeRequest(RealmUiAction action) {
        requireNonNull(action);
        if (awaitingState) {
            return none();
        }
        var request = state.filter(current -> current.availableActions().contains(action))
                .map(current -> new RealmUiRequest(current.ticket(), action));
        awaitingState = request.isSome();
        return request;
    }

    /** Also used on disconnect, screen close or transport failure; never retry a spent ticket. */
    public void clear() {
        state = none();
        awaitingState = false;
    }
}
