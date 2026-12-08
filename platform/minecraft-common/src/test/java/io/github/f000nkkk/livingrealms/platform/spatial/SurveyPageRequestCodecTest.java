package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class SurveyPageRequestCodecTest {

    private static final UUID SESSION = new UUID(1, 2);
    private static final UUID SURVEY = new UUID(3, 4);
    private static final int START_OFFSET = Byte.BYTES + 2 * Long.BYTES;

    private static byte[] encode(SurveyPageRequest request) {
        return SurveyPageRequestCodec.encode(request).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void reject(byte[] bytes, SurveyPageRequestCodec.Error error) {
        assertTrue(SurveyPageRequestCodec.decode(bytes).isErrAnd(error::equals));
    }

    @Test
    void exactSizesAndBothRequestForms() {
        var initial = new SurveyPageRequest(SESSION, none(), 0);
        var continuation = new SurveyPageRequest(SESSION, some(SURVEY), 512);
        for (var request : java.util.List.of(initial, continuation,
                new SurveyPageRequest(SESSION, some(SURVEY), SampleArchiveCodec.MAX_BLOCKS - 1))) {
            byte[] bytes = encode(request);
            assertEquals(request.surveyId().isNone() ? 21 : 37, bytes.length);
            assertEquals(1, bytes[0]);
            assertEquals(request.start(), ByteBuffer.wrap(bytes).getInt(START_OFFSET));
            assertTrue(SurveyPageRequestCodec.decode(bytes).isOkAnd(request::equals));
        }
    }

    @Test
    void rejectsMalformedLengthVersionAndCursor() {
        byte[] first = encode(new SurveyPageRequest(SESSION, none(), 0));
        byte[] later = encode(new SurveyPageRequest(SESSION, some(SURVEY), 1));
        reject(null, SurveyPageRequestCodec.Error.LENGTH);
        for (int length = 0; length <= SurveyPageRequestCodec.MAX_BYTES + 1; length++) {
            if (length != first.length && length != later.length) {
                reject(Arrays.copyOf(later, length), SurveyPageRequestCodec.Error.LENGTH);
            }
        }
        byte[] bytes = first.clone();
        bytes[0] = 2;
        reject(bytes, SurveyPageRequestCodec.Error.VERSION);
        for (int start : new int[] {-1, 1, SampleArchiveCodec.MAX_BLOCKS, Integer.MAX_VALUE}) {
            bytes = first.clone();
            ByteBuffer.wrap(bytes).putInt(START_OFFSET, start);
            reject(bytes, SurveyPageRequestCodec.Error.RANGE);
            assertTrue(SurveyPageRequestCodec.encode(new SurveyPageRequest(SESSION, none(), start))
                    .isErrAnd(SurveyPageRequestCodec.Error.RANGE::equals));
        }
        for (int start : new int[] {-1, 0, SampleArchiveCodec.MAX_BLOCKS}) {
            bytes = later.clone();
            ByteBuffer.wrap(bytes).putInt(START_OFFSET, start);
            reject(bytes, SurveyPageRequestCodec.Error.RANGE);
            assertTrue(SurveyPageRequestCodec.encode(new SurveyPageRequest(SESSION, some(SURVEY), start))
                    .isErrAnd(SurveyPageRequestCodec.Error.RANGE::equals));
        }
        assertThrows(NullPointerException.class, () -> new SurveyPageRequest(null, none(), 0));
        assertThrows(NullPointerException.class, () -> new SurveyPageRequest(SESSION, null, 0));
        assertThrows(NullPointerException.class, () -> SurveyPageRequestCodec.encode(null));
    }

    @Test
    void gateDoesNotReadForInvalidOrStaleSubscriptions() {
        var calls = new AtomicInteger();
        java.util.function.Supplier<io.github.f000nkkk.livingrealms.foundation.types.Option<SurveyPageDelivery>> reader = () -> {
            calls.incrementAndGet();
            return none();
        };
        var first = new SurveyPageRequest(SESSION, none(), 0);
        assertTrue(SurveyPageRequestGate.read(first, none(), reader).isNone());
        assertTrue(SurveyPageRequestGate.read(first, some(SURVEY), reader).isNone());
        assertTrue(SurveyPageRequestGate.read(new SurveyPageRequest(SESSION, none(), 1), some(SESSION), reader).isNone());
        assertEquals(0, calls.get());
        assertTrue(SurveyPageRequestGate.read(first, some(SESSION), reader).isNone());
        assertEquals(1, calls.get());
        assertTrue(SurveyPageRequestGate.read(new SurveyPageRequest(SESSION, some(SURVEY), 1), some(SESSION), reader).isNone());
        assertEquals(2, calls.get());
        assertThrows(NullPointerException.class, () -> SurveyPageRequestGate.read(null, some(SESSION), reader));
        assertThrows(NullPointerException.class, () -> SurveyPageRequestGate.read(first, null, reader));
        assertThrows(NullPointerException.class, () -> SurveyPageRequestGate.read(first, some(SESSION), null));
        assertThrows(NullPointerException.class, () -> SurveyPageRequestGate.read(first, some(SESSION), () -> null));
    }
}
