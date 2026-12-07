package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** One authenticated-connection intent carrying a previously issued UI ticket. */
public record UiRequest<A extends UiAction>(UUID ticket, A action) {

    public UiRequest {
        requireNonNull(ticket);
        requireNonNull(action);
    }
}
