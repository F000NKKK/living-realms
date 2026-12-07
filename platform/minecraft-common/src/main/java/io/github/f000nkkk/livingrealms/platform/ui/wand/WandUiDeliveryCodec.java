package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** A distinct delivery envelope; the nested state retains its v1 encoding. */
public final class WandUiDeliveryCodec {

    private static final int PREFIX_BYTES = 1 + 2 * Long.BYTES;
    private static final int REFRESH = 0;
    private static final int OPEN = 1;
    public static final int MAX_BYTES = PREFIX_BYTES + WandUiStateCodec.MAX_BYTES;

    private WandUiDeliveryCodec() {}

    public static byte[] encode(WandUiDelivery delivery) {
        requireNonNull(delivery);
        var state = WandUiStateCodec.encode(delivery.state());
        var bytes = new byte[PREFIX_BYTES + state.length];
        ByteBuffer.wrap(bytes).put((byte) (delivery.open() ? OPEN : REFRESH))
                .putLong(delivery.session().getMostSignificantBits())
                .putLong(delivery.session().getLeastSignificantBits()).put(state);
        return bytes;
    }

    public static WandUiDelivery decode(byte[] bytes) {
        requireNonNull(bytes);
        if (bytes.length <= PREFIX_BYTES || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Invalid wand delivery length");
        }
        boolean open = switch (Byte.toUnsignedInt(bytes[0])) {
            case OPEN -> true;
            case REFRESH -> false;
            default -> throw new IllegalArgumentException("Invalid wand delivery kind");
        };
        var buffer = ByteBuffer.wrap(bytes, 1, 2 * Long.BYTES);
        var session = new UUID(buffer.getLong(), buffer.getLong());
        return new WandUiDelivery(open, session,
                WandUiStateCodec.decode(Arrays.copyOfRange(bytes, PREFIX_BYTES, bytes.length)));
    }
}
