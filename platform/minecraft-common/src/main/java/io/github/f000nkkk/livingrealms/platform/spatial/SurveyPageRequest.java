package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

/** Read-only request under a previously admitted wand UI subscription. */
public record SurveyPageRequest(UUID session, Option<UUID> surveyId, int start) {

    public SurveyPageRequest {
        requireNonNull(session);
        requireNonNull(surveyId);
    }

    /** Initial request starts at zero; continuation is tied to one published survey. */
    public boolean valid() {
        return start >= 0 && start < SampleArchiveCodec.MAX_BLOCKS
                && (start == 0) == surveyId.isNone();
    }
}
