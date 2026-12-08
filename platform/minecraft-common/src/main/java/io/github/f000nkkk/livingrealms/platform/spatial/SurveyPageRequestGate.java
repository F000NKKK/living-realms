package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static java.util.Objects.requireNonNull;

/** Scope admission is not transport authentication; caller must check live player/origin and ingress first. */
public final class SurveyPageRequestGate {

    private SurveyPageRequestGate() {}

    /** Never consult historical evidence for an invalid cursor or unadmitted subscription. */
    public static Option<SurveyPageDelivery> read(SurveyPageRequest request, Option<UUID> currentSession,
            Supplier<Option<SurveyPageDelivery>> reader) {
        requireNonNull(request);
        requireNonNull(currentSession);
        requireNonNull(reader);
        if (!request.valid() || !currentSession.isSomeAnd(request.session()::equals)) {
            return none();
        }
        return requireNonNull(reader.get());
    }
}
