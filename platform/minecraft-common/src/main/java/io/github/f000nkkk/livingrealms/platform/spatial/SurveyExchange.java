package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** One read attempt. Correlation is independent of subscription and survey authorization. */
public final class SurveyExchange {

    private SurveyExchange() {}

    public record Request(UUID attempt, SurveyPageRequest request) {
        public Request {
            requireNonNull(attempt);
            requireNonNull(request);
        }

        public boolean matches(Reply reply) {
            var delivery = reply.delivery();
            return attempt.equals(reply.attempt()) && request.session().equals(delivery.scope().session())
                    && request.start() == delivery.page().start()
                    && !request.surveyId().isSomeAnd(id -> !id.equals(delivery.page().surveyId()));
        }
    }

    public record Reply(UUID attempt, SurveyPageDelivery delivery) {
        public Reply {
            requireNonNull(attempt);
            requireNonNull(delivery);
        }
    }
}
