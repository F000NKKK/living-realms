package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** One authenticated-connection intent carrying a previously issued UI ticket. */
public record RealmUiRequest(UUID ticket, RealmUiAction action) {

    public RealmUiRequest {
        requireNonNull(ticket);
        requireNonNull(action);
    }
}
