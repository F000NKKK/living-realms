package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Bounded versioned S2C projection, independent of Minecraft and Netty. */
public final class ZoneOverlayCodec {

    private static final int VERSION = 2;
    private static final int MAX_DIMENSION_BYTES = 255;
    private static final int HEADER_BYTES = 3 + Long.BYTES;
    private static final int OUTLINE_BYTES = 7 * Integer.BYTES;
    private static final int MAX_OUTLINES = ZoneOverlay.MAX_ZONES + 1;
    private static final int RGB_MASK = 0xffffff;

    public static final int MAX_BYTES = HEADER_BYTES + MAX_DIMENSION_BYTES + MAX_OUTLINES * OUTLINE_BYTES;

    private ZoneOverlayCodec() {}

    public static byte[] encode(ZoneOverlayFrame frame) {
        byte[] dimension = frame.dimension().toString().getBytes(StandardCharsets.US_ASCII);
        var outlines = frame.overlay().outlines();
        checkDimension(dimension.length);
        checkCount(outlines.size());
        var buffer = ByteBuffer.allocate(HEADER_BYTES + dimension.length + outlines.size() * OUTLINE_BYTES);
        buffer.put((byte) VERSION).put((byte) dimension.length).put(dimension).put((byte) outlines.size());
        buffer.putLong(frame.sequence());
        for (var outline : outlines) {
            checkColor(outline.rgb());
            putPoint(buffer, outline.bounds().min());
            putPoint(buffer, outline.bounds().max());
            buffer.putInt(outline.rgb());
        }
        return buffer.array();
    }

    public static ZoneOverlayFrame decode(byte[] bytes) {
        if (bytes.length < HEADER_BYTES || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Invalid overlay frame length");
        }
        var buffer = ByteBuffer.wrap(bytes);
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            throw new IllegalArgumentException("Unsupported overlay version");
        }
        int length = Byte.toUnsignedInt(buffer.get());
        checkDimension(length);
        if (buffer.remaining() < length + 1 + Long.BYTES) {
            throw new IllegalArgumentException("Truncated dimension");
        }
        byte[] name = new byte[length];
        buffer.get(name);
        var dimension = NamespacedId.parse(new String(name, StandardCharsets.US_ASCII))
                .unwrapOrElse(error -> { throw new IllegalArgumentException("Invalid overlay dimension: " + error); });
        int count = Byte.toUnsignedInt(buffer.get());
        checkCount(count);
        long sequence = buffer.getLong();
        if (buffer.remaining() != count * OUTLINE_BYTES) {
            throw new IllegalArgumentException("Invalid outline payload length");
        }
        var outlines = new ArrayList<ZoneOverlay.Outline>(count);
        for (int i = 0; i < count; i++) {
            var bounds = new Cuboid(readPoint(buffer), readPoint(buffer));
            int rgb = buffer.getInt();
            checkColor(rgb);
            outlines.add(new ZoneOverlay.Outline(bounds, rgb));
        }
        return new ZoneOverlayFrame(dimension, new ZoneOverlay(outlines), sequence);
    }

    private static void checkDimension(int length) {
        if (length == 0 || length > MAX_DIMENSION_BYTES) {
            throw new IllegalArgumentException("Invalid overlay dimension length");
        }
    }

    private static void checkCount(int count) {
        if (count > MAX_OUTLINES) {
            throw new IllegalArgumentException("Too many overlay outlines");
        }
    }

    private static void checkColor(int color) {
        if ((color & ~RGB_MASK) != 0) {
            throw new IllegalArgumentException("Invalid overlay RGB");
        }
    }

    private static void putPoint(ByteBuffer buffer, BlockPoint point) {
        buffer.putInt(point.x()).putInt(point.y()).putInt(point.z());
    }

    private static BlockPoint readPoint(ByteBuffer buffer) {
        return new BlockPoint(buffer.getInt(), buffer.getInt(), buffer.getInt());
    }
}
