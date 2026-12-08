package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class SurveyExchangeTest {

    private static final UUID SESSION = new UUID(1, 2);
    private static final UUID SURVEY = new UUID(3, 4);
    private static final UUID ATTEMPT = new UUID(5, 6);
    private static final Revision REV = new Revision(1);
    private static final SurveyPageRequest FIRST = new SurveyPageRequest(SESSION, none(), 0);
    private static final SurveyPageRequest NEXT = new SurveyPageRequest(SESSION, some(SURVEY), 1);

    private static SurveyPageDelivery delivery(UUID session, UUID survey, int start) {
        return new SurveyPageDelivery(new SurveyPageDelivery.Scope(session, new NamespacedId("test", "world"),
                SESSION, REV, SURVEY, REV, new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0)), Axis.X),
                new SurveyPageCodec.Page(survey, 2, start, List.of(Observation.PLACEMENT)));
    }

    private static SurveyExchange.Reply reply(SurveyExchange.Request request) {
        return new SurveyExchange.Reply(request.attempt(), delivery(SESSION, SURVEY, request.request().start()));
    }

    @Test
    void roundTripAndBoundedEnvelopeErrors() {
        for (var logical : List.of(FIRST, NEXT)) {
            var request = new SurveyExchange.Request(ATTEMPT, logical);
            var bytes = SurveyExchangeCodec.encodeRequest(request).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(logical.start() == 0 ? 37 : 53, bytes.length);
            assertTrue(SurveyExchangeCodec.decodeRequest(bytes).isOkAnd(request::equals));
            var response = reply(request);
            var encoded = SurveyExchangeCodec.encodeReply(response).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(SurveyExchangeCodec.PREFIX_BYTES + SurveyPageDeliveryCodec.encode(response.delivery())
                    .ok().toOptional().orElseThrow().length, encoded.length);
            assertTrue(SurveyExchangeCodec.decodeReply(encoded).isOkAnd(response::equals));
            bytes[SurveyExchangeCodec.PREFIX_BYTES] = 9;
            encoded[SurveyExchangeCodec.PREFIX_BYTES] = 9;
            assertTrue(SurveyExchangeCodec.decodeRequest(bytes).isErrAnd(SurveyExchangeCodec.Error.REQUEST::equals));
            assertTrue(SurveyExchangeCodec.decodeReply(encoded).isErrAnd(SurveyExchangeCodec.Error.DELIVERY::equals));
        }
        for (byte[] bytes : new byte[][] {null, new byte[0], new byte[16], new byte[902]}) {
            assertTrue(SurveyExchangeCodec.decodeRequest(bytes).isErrAnd(SurveyExchangeCodec.Error.LENGTH::equals));
            assertTrue(SurveyExchangeCodec.decodeReply(bytes).isErrAnd(SurveyExchangeCodec.Error.LENGTH::equals));
        }
        assertEquals(53, SurveyExchangeCodec.MAX_REQUEST_BYTES);
        assertEquals(901, SurveyExchangeCodec.MAX_REPLY_BYTES);
        assertTrue(SurveyExchangeCodec.decodeRequest(new byte[54]).isErrAnd(SurveyExchangeCodec.Error.LENGTH::equals));
        assertTrue(SurveyExchangeCodec.encodeRequest(new SurveyExchange.Request(ATTEMPT,
                new SurveyPageRequest(SESSION, none(), 1))).isErrAnd(SurveyExchangeCodec.Error.REQUEST::equals));
        assertTrue(SurveyExchangeCodec.encodeReply(new SurveyExchange.Reply(ATTEMPT,
                delivery(SESSION, SURVEY, 2))).isErrAnd(SurveyExchangeCodec.Error.DELIVERY::equals));
        assertThrows(NullPointerException.class, () -> SurveyExchangeCodec.encodeRequest(null));
        assertThrows(NullPointerException.class, () -> SurveyExchangeCodec.encodeReply(null));
        assertThrows(NullPointerException.class, () -> new SurveyExchange.Request(null, FIRST));
        assertThrows(NullPointerException.class, () -> new SurveyExchange.Request(ATTEMPT, null));
        assertThrows(NullPointerException.class, () -> new SurveyExchange.Reply(null, delivery(SESSION, SURVEY, 0)));
        assertThrows(NullPointerException.class, () -> new SurveyExchange.Reply(ATTEMPT, null));
    }

    @Test
    void exactCorrelationRejectsEveryMismatch() {
        var first = new SurveyExchange.Request(ATTEMPT, FIRST);
        var next = new SurveyExchange.Request(ATTEMPT, NEXT);
        assertTrue(first.matches(reply(first)));
        assertTrue(next.matches(reply(next)));
        assertFalse(next.matches(new SurveyExchange.Reply(SESSION, delivery(SESSION, SURVEY, 1))));
        assertFalse(next.matches(new SurveyExchange.Reply(ATTEMPT, delivery(ATTEMPT, SURVEY, 1))));
        assertFalse(next.matches(new SurveyExchange.Reply(ATTEMPT, delivery(SESSION, SURVEY, 0))));
        assertFalse(next.matches(new SurveyExchange.Reply(ATTEMPT, delivery(SESSION, ATTEMPT, 1))));
    }

    private static SurveyExchange.Request tick(SurveyReadRetry retry) {
        return retry.tick().toOptional().orElseThrow();
    }

    private static void waitTimeout(SurveyReadRetry retry) {
        for (int i = 1; i < SurveyReadRetry.TIMEOUT_TICKS; i++) {
            assertTrue(retry.tick().isNone());
        }
    }

    @Test
    void timeoutRetriesHaveFreshCorrelationAndFiniteLifetime() {
        var retry = new SurveyReadRetry();
        assertFalse(retry.pending());
        assertTrue(retry.tick().isNone());
        assertFalse(retry.accept(new SurveyExchange.Reply(ATTEMPT, delivery(SESSION, SURVEY, 0))));
        assertFalse(retry.start(new SurveyPageRequest(SESSION, none(), 1)));
        assertThrows(NullPointerException.class, () -> retry.start(null));
        assertThrows(NullPointerException.class, () -> retry.accept(null));
        assertTrue(retry.start(FIRST));
        assertFalse(retry.start(NEXT));
        var first = tick(retry);
        assertEquals(FIRST, first.request());
        waitTimeout(retry);
        var second = tick(retry);
        assertNotEquals(first.attempt(), second.attempt());
        assertFalse(retry.accept(reply(first)));
        waitTimeout(retry);
        var third = tick(retry);
        assertNotEquals(second.attempt(), third.attempt());
        assertFalse(retry.accept(reply(second)));
        waitTimeout(retry);
        assertTrue(retry.tick().isNone());
        assertFalse(retry.pending());
        assertFalse(retry.accept(reply(third)));
        assertTrue(retry.start(FIRST));
        var fresh = tick(retry);
        assertNotEquals(third.attempt(), fresh.attempt());
        assertFalse(retry.accept(reply(third)));
        assertTrue(retry.accept(reply(fresh)));
        assertFalse(retry.pending());
        assertFalse(retry.accept(reply(fresh)));
        assertTrue(retry.start(NEXT));
        var continuation = tick(retry);
        retry.clear();
        assertFalse(retry.accept(reply(continuation)));
    }
}
