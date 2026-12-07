package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.List;
import java.util.UUID;

/** Authoritative feature snapshot; context and action vocabulary are supplied by the feature. */
public interface UiState<A extends UiAction, C> {

    UUID ticket();

    C context();

    List<A> availableActions();
}
