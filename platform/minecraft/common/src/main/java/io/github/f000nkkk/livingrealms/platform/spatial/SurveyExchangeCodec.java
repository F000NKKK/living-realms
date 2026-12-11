package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Transport v2: fixed attempt UUID prefix followed by an independently versioned domain body. */
public final class SurveyExchangeCodec {

    public enum Error { LENGTH, REQUEST, DELIVERY }

    public static final int PREFIX_BYTES = 2 * Long.BYTES;
    public static final int MAX_REQUEST_BYTES = PREFIX_BYTES + SurveyPageRequestCodec.MAX_BYTES;
    public static final int MAX_REPLY_BYTES = PREFIX_BYTES + SurveyPageDeliveryCodec.MAX_BYTES;

    private SurveyExchangeCodec() {}

    public static Result<byte[], Error> encodeRequest(SurveyExchange.Request value) {
        requireNonNull(value);
        return SurveyPageRequestCodec.encode(value.request()).<Error>mapErr(error -> Error.REQUEST)
                .map(body -> prefix(value.attempt(), body));
    }

    public static Result<byte[], Error> encodeReply(SurveyExchange.Reply value) {
        requireNonNull(value);
        return SurveyPageDeliveryCodec.encode(value.delivery()).<Error>mapErr(error -> Error.DELIVERY)
                .map(body -> prefix(value.attempt(), body));
    }

    public static Result<SurveyExchange.Request, Error> decodeRequest(byte[] bytes) {
        if (!validLength(bytes, MAX_REQUEST_BYTES)) {
            return err(Error.LENGTH);
        }
        return SurveyPageRequestCodec.decode(body(bytes)).<Error>mapErr(error -> Error.REQUEST)
                .map(request -> new SurveyExchange.Request(attempt(bytes), request));
    }

    public static Result<SurveyExchange.Reply, Error> decodeReply(byte[] bytes) {
        if (!validLength(bytes, MAX_REPLY_BYTES)) {
            return err(Error.LENGTH);
        }
        return SurveyPageDeliveryCodec.decode(body(bytes)).<Error>mapErr(error -> Error.DELIVERY)
                .map(delivery -> new SurveyExchange.Reply(attempt(bytes), delivery));
    }

    private static boolean validLength(byte[] bytes, int max) {
        return bytes != null && bytes.length > PREFIX_BYTES && bytes.length <= max;
    }

    private static byte[] prefix(UUID attempt, byte[] body) {
        return ByteBuffer.allocate(PREFIX_BYTES + body.length)
                .putLong(attempt.getMostSignificantBits()).putLong(attempt.getLeastSignificantBits())
                .put(body).array();
    }

    private static UUID attempt(byte[] bytes) {
        var buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static byte[] body(byte[] bytes) {
        return Arrays.copyOfRange(bytes, PREFIX_BYTES, bytes.length);
    }
}
