package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Detached historical page scoped to a server-issued feature session and exact geometry. */
public record SurveyPageDelivery(Scope scope, SurveyPageCodec.Page page) {

    public SurveyPageDelivery {
        requireNonNull(scope);
        requireNonNull(page);
    }

    public record Scope(UUID session, NamespacedId dimension, UUID source, Revision sourceRevision,
            UUID destination, Revision destinationRevision, Cuboid bounds, Axis axis) {
        public Scope {
            requireNonNull(session);
            requireNonNull(dimension);
            requireNonNull(source);
            requireNonNull(sourceRevision);
            requireNonNull(destination);
            requireNonNull(destinationRevision);
            requireNonNull(bounds);
            requireNonNull(axis);
        }
    }

    /** Only call with a completed page obtained through the authorized service. */
    public static SurveyPageDelivery from(UUID session, SampleCaptureService.CompletedPage completed) {
        var survey = completed.survey();
        var source = survey.source();
        var destination = survey.destination();
        return new SurveyPageDelivery(new Scope(session, source.definition().dimension(),
                source.id(), source.revision(), destination.id(), destination.revision(),
                survey.bounds(), survey.axis()), SurveyPageCodec.Page.from(completed));
    }

    /** Transport must independently authenticate the connection; UUID equality is not authorization. */
    public boolean matches(Scope expected, UUID surveyId) {
        return scope.equals(expected) && page.surveyId().equals(surveyId);
    }
}
