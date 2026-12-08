package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static java.util.Objects.requireNonNull;

/** Local presentation preference plus one context-bound, consumable reload intent. */
public final class SurveyViewControls {

    private boolean enabled = true;
    private Option<ClientSurveyDownload.Context> refresh = none();

    public boolean enabled() {
        return enabled;
    }

    public boolean toggle(Option<ClientSurveyDownload.Context> current) {
        requireNonNull(current);
        if (current.isNone()) {
            return false;
        }
        enabled = !enabled;
        clearIntent();
        return true;
    }

    /** Repeated clicks coalesce; no queue and no request crosses a context transition. */
    public boolean requestRefresh(Option<ClientSurveyDownload.Context> current) {
        requireNonNull(current);
        if (!enabled || current.isNone()) {
            return false;
        }
        refresh = current;
        return true;
    }

    public boolean consumeRefresh(Option<ClientSurveyDownload.Context> current) {
        requireNonNull(current);
        boolean accepted = enabled && refresh.isSomeAnd(expected -> current.isSomeAnd(expected::matches));
        clearIntent();
        return accepted;
    }

    /** UI teardown drops actions, but preserves the local preference for this client run. */
    public void clearIntent() {
        refresh = none();
    }
}
