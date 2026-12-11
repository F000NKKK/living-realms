package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Fixed-size, versioned C2S request; page size is server-controlled. */
public final class SurveyPageRequestCodec {

    public enum Error { LENGTH, VERSION, RANGE }

    private static final int VERSION = 1;
    public static final int INITIAL_BYTES = Byte.BYTES + 2 * Long.BYTES + Integer.BYTES;
    public static final int MAX_BYTES = INITIAL_BYTES + 2 * Long.BYTES;

    private SurveyPageRequestCodec() {}

    public static Result<byte[], Error> encode(SurveyPageRequest request) {
        requireNonNull(request);
        if (!request.valid()) {
            return err(Error.RANGE);
        }
        var buffer = ByteBuffer.allocate(request.surveyId().isNone() ? INITIAL_BYTES : MAX_BYTES);
        buffer.put((byte) VERSION);
        putUuid(buffer, request.session());
        buffer.putInt(request.start());
        request.surveyId().inspect(id -> putUuid(buffer, id));
        return ok(buffer.array());
    }

    public static Result<SurveyPageRequest, Error> decode(byte[] bytes) {
        if (bytes == null || (bytes.length != INITIAL_BYTES && bytes.length != MAX_BYTES)) {
            return err(Error.LENGTH);
        }
        var buffer = ByteBuffer.wrap(bytes);
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            return err(Error.VERSION);
        }
        var session = readUuid(buffer);
        int start = buffer.getInt();
        io.github.f000nkkk.livingrealms.foundation.types.Option<UUID> surveyId = bytes.length == MAX_BYTES ? some(readUuid(buffer)) : none();
        var request = new SurveyPageRequest(session, surveyId, start);
        return request.valid() ? ok(request) : err(Error.RANGE);
    }

    private static void putUuid(ByteBuffer buffer, UUID id) {
        buffer.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(ByteBuffer buffer) {
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
