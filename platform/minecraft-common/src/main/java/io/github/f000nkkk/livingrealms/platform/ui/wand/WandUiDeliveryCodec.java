package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.Arrays;

import static java.util.Objects.requireNonNull;

/** A distinct delivery envelope; the nested state retains its v1 encoding. */
public final class WandUiDeliveryCodec {

    private static final int PREFIX_BYTES = 1;
    private static final int REFRESH = 0;
    private static final int OPEN = 1;
    public static final int MAX_BYTES = PREFIX_BYTES + WandUiStateCodec.MAX_BYTES;

    private WandUiDeliveryCodec() {}

    public static byte[] encode(WandUiDelivery delivery) {
        requireNonNull(delivery);
        var state = WandUiStateCodec.encode(delivery.state());
        var bytes = new byte[PREFIX_BYTES + state.length];
        bytes[0] = (byte) (delivery.open() ? OPEN : REFRESH);
        System.arraycopy(state, 0, bytes, PREFIX_BYTES, state.length);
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
        return new WandUiDelivery(open,
                WandUiStateCodec.decode(Arrays.copyOfRange(bytes, PREFIX_BYTES, bytes.length)));
    }
}
