package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Versioned S2C envelope for a bounded historical survey page. */
public final class SurveyPageDeliveryCodec {

    public enum Error { LENGTH, VERSION, DIMENSION, REVISION, BOUNDS, AXIS, PAGE }

    private static final int VERSION = 1;
    private static final int AXIS_X = 0;
    private static final int AXIS_Z = 1;
    private static final int MAX_DIMENSION_BYTES = 255;
    static final int FIXED_BYTES = 3 * Byte.BYTES + 8 * Long.BYTES + 6 * Integer.BYTES;
    public static final int MAX_BYTES = FIXED_BYTES + MAX_DIMENSION_BYTES + SurveyPageCodec.MAX_BYTES;

    private SurveyPageDeliveryCodec() {}

    public static Result<byte[], Error> encode(SurveyPageDelivery delivery) {
        requireNonNull(delivery);
        var scope = delivery.scope();
        byte[] dimension = scope.dimension().toString().getBytes(StandardCharsets.US_ASCII);
        if (dimension.length > MAX_DIMENSION_BYTES) {
            return err(Error.DIMENSION);
        }
        if (!validRevisions(scope.sourceRevision().value(), scope.destinationRevision().value())) {
            return err(Error.REVISION);
        }
        return SurveyPageCodec.encode(delivery.page()).<Error>mapErr(error -> Error.PAGE)
                .andThen(body -> {
                    if (!fits(scope.bounds(), delivery.page().total())) {
                        return err(Error.BOUNDS);
                    }
                    var buffer = ByteBuffer.allocate(FIXED_BYTES + dimension.length + body.length);
                    buffer.put((byte) VERSION).put((byte) dimension.length).put(dimension);
                    putUuid(buffer, scope.session());
                    putUuid(buffer, scope.source());
                    buffer.putLong(scope.sourceRevision().value());
                    putUuid(buffer, scope.destination());
                    buffer.putLong(scope.destinationRevision().value());
                    putPoint(buffer, scope.bounds().min());
                    putPoint(buffer, scope.bounds().max());
                    buffer.put((byte) (scope.axis() == Axis.X ? AXIS_X : AXIS_Z));
                    buffer.put(body);
                    return ok(buffer.array());
                });
    }

    public static Result<SurveyPageDelivery, Error> decode(byte[] bytes) {
        if (bytes == null || bytes.length <= FIXED_BYTES + SurveyPageCodec.HEADER_BYTES || bytes.length > MAX_BYTES) {
            return err(Error.LENGTH);
        }
        var buffer = ByteBuffer.wrap(bytes);
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            return err(Error.VERSION);
        }
        int dimensionLength = Byte.toUnsignedInt(buffer.get());
        if (dimensionLength == 0) {
            return err(Error.DIMENSION);
        }
        if (bytes.length <= FIXED_BYTES + dimensionLength + SurveyPageCodec.HEADER_BYTES) {
            return err(Error.LENGTH);
        }
        byte[] dimensionBytes = new byte[dimensionLength];
        buffer.get(dimensionBytes);
        return NamespacedId.parse(new String(dimensionBytes, StandardCharsets.US_ASCII))
                .<Error>mapErr(error -> Error.DIMENSION)
                .andThen(dimension -> decodeScope(buffer, dimension));
    }

    private static Result<SurveyPageDelivery, Error> decodeScope(ByteBuffer buffer, NamespacedId dimension) {
        var session = readUuid(buffer);
        var source = readUuid(buffer);
        long sourceRevision = buffer.getLong();
        var destination = readUuid(buffer);
        long destinationRevision = buffer.getLong();
        if (!validRevisions(sourceRevision, destinationRevision)) {
            return err(Error.REVISION);
        }
        var min = readPoint(buffer);
        var max = readPoint(buffer);
        if (min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
            return err(Error.BOUNDS);
        }
        int axis = Byte.toUnsignedInt(buffer.get());
        if (axis != AXIS_X && axis != AXIS_Z) {
            return err(Error.AXIS);
        }
        var scope = new SurveyPageDelivery.Scope(session, dimension, source, new Revision(sourceRevision),
                destination, new Revision(destinationRevision), new Cuboid(min, max),
                axis == AXIS_X ? Axis.X : Axis.Z);
        byte[] body = new byte[buffer.remaining()];
        buffer.get(body);
        return SurveyPageCodec.decode(body).<Error>mapErr(error -> Error.PAGE).andThen(page ->
                fits(scope.bounds(), page.total()) ? ok(new SurveyPageDelivery(scope, page)) : err(Error.BOUNDS));
    }

    private static boolean validRevisions(long source, long destination) {
        return source > 0 && destination > 0;
    }

    private static boolean fits(Cuboid bounds, int total) {
        return bounds.fitsVolume(total) && bounds.volume() == total;
    }

    private static void putUuid(ByteBuffer buffer, UUID value) {
        buffer.putLong(value.getMostSignificantBits()).putLong(value.getLeastSignificantBits());
    }

    private static UUID readUuid(ByteBuffer buffer) {
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static void putPoint(ByteBuffer buffer, BlockPoint value) {
        buffer.putInt(value.x()).putInt(value.y()).putInt(value.z());
    }

    private static BlockPoint readPoint(ByteBuffer buffer) {
        return new BlockPoint(buffer.getInt(), buffer.getInt(), buffer.getInt());
    }
}
