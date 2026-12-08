package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyPageDeliveryCodecTest {

    private static final UUID SESSION = new UUID(1, 2);
    private static final UUID SOURCE = new UUID(3, 4);
    private static final UUID DESTINATION = new UUID(5, 6);
    private static final UUID SURVEY = new UUID(7, 8);
    private static final NamespacedId DIMENSION = new NamespacedId("test", "world");
    private static final int DIM_BYTES = DIMENSION.toString().length();
    private static final int SOURCE_REV = 2 + DIM_BYTES + 4 * Long.BYTES;
    private static final int DEST_REV = SOURCE_REV + 3 * Long.BYTES;
    private static final int MIN = DEST_REV + Long.BYTES;
    private static final int MAX = MIN + 3 * Integer.BYTES;
    private static final int AXIS = MAX + 3 * Integer.BYTES;
    private static final int BODY = AXIS + 1;
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-2, 4, 8), new BlockPoint(1, 4, 8));
    private static final SurveyPageCodec.Page PAGE = new SurveyPageCodec.Page(SURVEY, 4, 2,
            List.of(Observation.PLACEMENT, Observation.UNAVAILABLE));

    private static SurveyPageDelivery.Scope scope(NamespacedId dimension, long sourceRev, long destRev,
            Cuboid bounds, Axis axis) {
        return new SurveyPageDelivery.Scope(SESSION, dimension, SOURCE, new Revision(sourceRev),
                DESTINATION, new Revision(destRev), bounds, axis);
    }

    private static SurveyPageDelivery delivery(Axis axis) {
        return new SurveyPageDelivery(scope(DIMENSION, 9, 10, BOUNDS, axis), PAGE);
    }

    private static byte[] encode(SurveyPageDelivery value) {
        return SurveyPageDeliveryCodec.encode(value).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SurveyPageDelivery decode(byte[] bytes) {
        return SurveyPageDeliveryCodec.decode(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void reject(byte[] bytes, SurveyPageDeliveryCodec.Error error) {
        assertTrue(SurveyPageDeliveryCodec.decode(bytes).isErrAnd(error::equals));
    }

    private static void reject(SurveyPageDelivery value, SurveyPageDeliveryCodec.Error error) {
        assertTrue(SurveyPageDeliveryCodec.encode(value).isErrAnd(error::equals));
    }

    @Test
    void exactScopeAndStableAxisRoundTrip() {
        for (var axis : Axis.values()) {
            var value = delivery(axis);
            byte[] bytes = encode(value);
            assertEquals(SurveyPageDeliveryCodec.FIXED_BYTES + DIM_BYTES + SurveyPageCodec.HEADER_BYTES + 2, bytes.length);
            assertEquals(1, bytes[0]);
            assertEquals(DIM_BYTES, Byte.toUnsignedInt(bytes[1]));
            assertEquals(axis == Axis.X ? 0 : 1, bytes[AXIS]);
            assertEquals(value, decode(bytes));
            assertTrue(value.matches(value.scope(), SURVEY));
            assertFalse(value.matches(value.scope(), SESSION));
            assertFalse(value.matches(scope(DIMENSION, 9, 11, BOUNDS, axis), SURVEY));
        }
    }

    @Test
    void maximumEnvelopeIsBounded() {
        var dimension = new NamespacedId("a", "b".repeat(253));
        int count = SampleCaptureService.SURVEY_PAGE_LIMIT;
        var bounds = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(count - 1, 0, 0));
        var value = new SurveyPageDelivery(scope(dimension, 1, 1, bounds, Axis.X),
                new SurveyPageCodec.Page(SURVEY, count, 0, Collections.nCopies(count, Observation.MATCHING)));
        byte[] bytes = encode(value);
        assertEquals(885, SurveyPageDeliveryCodec.MAX_BYTES);
        assertEquals(SurveyPageDeliveryCodec.MAX_BYTES, bytes.length);
        assertEquals(value, decode(bytes));
    }

    @Test
    void encoderRejectsInvalidScopeAndPage() {
        var dimension = new NamespacedId("a", "b".repeat(254));
        reject(new SurveyPageDelivery(scope(dimension, 9, 10, BOUNDS, Axis.X), PAGE), SurveyPageDeliveryCodec.Error.DIMENSION);
        reject(new SurveyPageDelivery(scope(DIMENSION, 0, 10, BOUNDS, Axis.X), PAGE), SurveyPageDeliveryCodec.Error.REVISION);
        reject(new SurveyPageDelivery(scope(DIMENSION, 9, 0, BOUNDS, Axis.X), PAGE), SurveyPageDeliveryCodec.Error.REVISION);
        var invalidPage = new SurveyPageCodec.Page(SURVEY, 4, 4, PAGE.observations());
        reject(new SurveyPageDelivery(delivery(Axis.X).scope(), invalidPage), SurveyPageDeliveryCodec.Error.PAGE);
        for (int end : new int[] {0, 2}) {
            var bounds = new Cuboid(BOUNDS.min(), new BlockPoint(end, 4, 8));
            reject(new SurveyPageDelivery(scope(DIMENSION, 9, 10, bounds, Axis.X), PAGE), SurveyPageDeliveryCodec.Error.BOUNDS);
        }
    }

    @Test
    void decoderRejectsMalformedEnvelopeWithoutConstructingInvalidRecords() {
        byte[] original = encode(delivery(Axis.X));
        reject((byte[]) null, SurveyPageDeliveryCodec.Error.LENGTH);
        reject(new byte[0], SurveyPageDeliveryCodec.Error.LENGTH);
        reject(new byte[SurveyPageDeliveryCodec.MAX_BYTES + 1], SurveyPageDeliveryCodec.Error.LENGTH);
        for (int size = 0; size <= BODY + SurveyPageCodec.HEADER_BYTES; size++) {
            reject(Arrays.copyOf(original, size), SurveyPageDeliveryCodec.Error.LENGTH);
        }
        byte[] bytes = original.clone();
        bytes[0] = 2;
        reject(bytes, SurveyPageDeliveryCodec.Error.VERSION);
        bytes = original.clone();
        bytes[1] = 0;
        reject(bytes, SurveyPageDeliveryCodec.Error.DIMENSION);
        bytes = original.clone();
        bytes[1] = (byte) 255;
        reject(bytes, SurveyPageDeliveryCodec.Error.LENGTH);
        bytes = original.clone();
        bytes[2] = (byte) 0xff;
        reject(bytes, SurveyPageDeliveryCodec.Error.DIMENSION);
        for (int offset : new int[] {SOURCE_REV, DEST_REV}) {
            for (long revision : new long[] {0, -1}) {
                bytes = original.clone();
                ByteBuffer.wrap(bytes).putLong(offset, revision);
                reject(bytes, SurveyPageDeliveryCodec.Error.REVISION);
            }
        }
        for (int coordinate = 0; coordinate < 3; coordinate++) {
            bytes = original.clone();
            ByteBuffer.wrap(bytes).putInt(MIN + coordinate * Integer.BYTES, Integer.MAX_VALUE);
            reject(bytes, SurveyPageDeliveryCodec.Error.BOUNDS);
        }
        for (int tag = 2; tag <= 255; tag++) {
            bytes = original.clone();
            bytes[AXIS] = (byte) tag;
            reject(bytes, SurveyPageDeliveryCodec.Error.AXIS);
        }
        bytes = original.clone();
        bytes[BODY] = 2;
        reject(bytes, SurveyPageDeliveryCodec.Error.PAGE);
        reject(Arrays.copyOf(original, original.length - 1), SurveyPageDeliveryCodec.Error.PAGE);
        reject(Arrays.copyOf(original, original.length + 1), SurveyPageDeliveryCodec.Error.PAGE);
        for (int end : new int[] {0, 2, Integer.MAX_VALUE}) {
            bytes = original.clone();
            ByteBuffer.wrap(bytes).putInt(MAX, end);
            reject(bytes, SurveyPageDeliveryCodec.Error.BOUNDS);
        }
    }
}
