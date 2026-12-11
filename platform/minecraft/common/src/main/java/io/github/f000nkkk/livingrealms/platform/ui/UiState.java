package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.List;
import java.util.UUID;

/** Authoritative feature snapshot; context and action vocabulary are supplied by the feature. */
public interface UiState<A extends UiAction, C> {

    UUID ticket();

    C context();

    List<A> availableActions();

    /** Parameterized form intents may override this without enumerating every possible value. */
    default boolean permits(A action) {
        return availableActions().contains(action);
    }
}
