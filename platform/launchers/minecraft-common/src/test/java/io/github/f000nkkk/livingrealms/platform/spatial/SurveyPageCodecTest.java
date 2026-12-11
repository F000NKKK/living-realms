package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyPageCodecTest {

    private static final UUID ID = new UUID(0x1020304050607080L, 0x1122334455667788L);
    private static final int LIMIT = SampleCaptureService.SURVEY_PAGE_LIMIT;
    private static final int TOTAL = SampleArchiveCodec.MAX_BLOCKS;
    private static final int HEADER = SurveyPageCodec.HEADER_BYTES;
    private static final int TOTAL_OFFSET = Byte.BYTES + 2 * Long.BYTES;
    private static final int START_OFFSET = TOTAL_OFFSET + Integer.BYTES;
    private static final int COUNT_OFFSET = START_OFFSET + Integer.BYTES;
    private static final List<Observation> ALL = List.of(Observation.MATCHING, Observation.PLACEMENT,
            Observation.CLEARANCE_CONFLICT, Observation.OTHER_MISMATCH, Observation.UNAVAILABLE);

    private static SurveyPageCodec.Page page(int total, int start, List<Observation> values) {
        return new SurveyPageCodec.Page(ID, total, start, values);
    }

    private static byte[] encode(SurveyPageCodec.Page page) {
        return SurveyPageCodec.encode(page).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SurveyPageCodec.Page decode(byte[] bytes) {
        return SurveyPageCodec.decode(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void stableWireTagsAndHeaderRoundTripAllCategories() {
        var page = page(9, 4, ALL);
        byte[] bytes = encode(page);
        assertEquals(27, HEADER);
        assertEquals(HEADER + ALL.size(), bytes.length);
        var buffer = ByteBuffer.wrap(bytes);
        assertEquals(1, Byte.toUnsignedInt(buffer.get()));
        assertEquals(ID.getMostSignificantBits(), buffer.getLong());
        assertEquals(ID.getLeastSignificantBits(), buffer.getLong());
        assertEquals(9, buffer.getInt());
        assertEquals(4, buffer.getInt());
        assertEquals(5, buffer.getShort());
        assertArrayEquals(new byte[] {0, 1, 2, 3, 4}, Arrays.copyOfRange(bytes, HEADER, bytes.length));
        assertEquals(page, decode(bytes));
    }

    @Test
    void minimumMaximumAndPartialPagesAreDetached() {
        var single = page(1, 0, List.of(Observation.MATCHING));
        assertEquals(single, decode(encode(single)));
        var input = new ArrayList<>(Collections.nCopies(LIMIT, Observation.UNAVAILABLE));
        var full = page(TOTAL, TOTAL - LIMIT, input);
        input.clear();
        byte[] bytes = encode(full);
        assertEquals(SurveyPageCodec.MAX_BYTES, bytes.length);
        assertEquals(full, decode(bytes));
        assertEquals(LIMIT, full.observations().size());
        assertThrows(UnsupportedOperationException.class, () -> full.observations().clear());
        var tail = page(TOTAL, TOTAL - 1, List.of(Observation.PLACEMENT));
        assertEquals(tail, decode(encode(tail)));
        var partial = page(TOTAL, 0, List.of(Observation.MATCHING));
        assertEquals(partial, decode(encode(partial)));
    }

    @Test
    void encoderRefusesEveryInvalidRangeWithoutAllocationOfPacket() {
        var one = List.of(Observation.MATCHING);
        for (var invalid : List.of(page(0, 0, one), page(-1, 0, one), page(TOTAL + 1, 0, one),
                page(2, -1, one), page(2, 2, one), page(2, Integer.MAX_VALUE, one),
                page(2, 0, List.of()), page(TOTAL, 0, Collections.nCopies(LIMIT + 1, Observation.MATCHING)),
                page(2, 1, ALL))) {
            assertTrue(SurveyPageCodec.encode(invalid).isErrAnd(SurveyPageCodec.Error.RANGE::equals));
        }
    }

    @Test
    void decoderRefusesTruncatedTrailingOversizedAndWrongVersion() {
        byte[] bytes = encode(page(5, 0, ALL));
        assertTrue(SurveyPageCodec.decode(null).isErrAnd(SurveyPageCodec.Error.LENGTH::equals));
        for (int size = 0; size < bytes.length; size++) {
            assertTrue(SurveyPageCodec.decode(Arrays.copyOf(bytes, size))
                    .isErrAnd(SurveyPageCodec.Error.LENGTH::equals));
        }
        assertTrue(SurveyPageCodec.decode(Arrays.copyOf(bytes, bytes.length + 1))
                .isErrAnd(SurveyPageCodec.Error.LENGTH::equals));
        assertTrue(SurveyPageCodec.decode(new byte[SurveyPageCodec.MAX_BYTES + 1])
                .isErrAnd(SurveyPageCodec.Error.LENGTH::equals));
        byte[] badCount = bytes.clone();
        ByteBuffer.wrap(badCount).putShort(COUNT_OFFSET, (short) -1);
        assertTrue(SurveyPageCodec.decode(badCount).isErrAnd(SurveyPageCodec.Error.LENGTH::equals));
        bytes[0] = 2;
        assertTrue(SurveyPageCodec.decode(bytes).isErrAnd(SurveyPageCodec.Error.VERSION::equals));
    }

    @Test
    void decoderRefusesInvalidRangeAndAllUnknownTags() {
        byte[] original = encode(page(9, 4, ALL));
        for (int invalidTotal : new int[] {0, -1, TOTAL + 1, 8}) {
            byte[] bytes = original.clone();
            ByteBuffer.wrap(bytes).putInt(TOTAL_OFFSET, invalidTotal);
            assertTrue(SurveyPageCodec.decode(bytes).isErrAnd(SurveyPageCodec.Error.RANGE::equals));
        }
        for (int invalidStart : new int[] {-1, 5, 9, Integer.MAX_VALUE}) {
            byte[] bytes = original.clone();
            ByteBuffer.wrap(bytes).putInt(START_OFFSET, invalidStart);
            assertTrue(SurveyPageCodec.decode(bytes).isErrAnd(SurveyPageCodec.Error.RANGE::equals));
        }
        for (int tag = ALL.size(); tag <= 255; tag++) {
            byte[] bytes = original.clone();
            bytes[bytes.length - 1] = (byte) tag;
            assertTrue(SurveyPageCodec.decode(bytes).isErrAnd(SurveyPageCodec.Error.CATEGORY::equals));
        }
    }
}
