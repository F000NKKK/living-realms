package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;

import java.nio.ByteBuffer;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Fixed ticket prefix followed by the versioned bounded action encoding. */
public final class WandUiRequestCodec {

    private static final int TICKET_BYTES = 2 * Long.BYTES;
    private static final int MIN_ACTION_BYTES = 2;
    public static final int MAX_BYTES = TICKET_BYTES + WandUiActionCodec.MAX_BYTES;

    private WandUiRequestCodec() {}

    public static byte[] encode(UiRequest<WandUiAction> request) {
        requireNonNull(request);
        byte[] action = WandUiActionCodec.encode(request.action());
        return ByteBuffer.allocate(TICKET_BYTES + action.length)
                .putLong(request.ticket().getMostSignificantBits())
                .putLong(request.ticket().getLeastSignificantBits())
                .put(action).array();
    }

    public static UiRequest<WandUiAction> decode(byte[] bytes) {
        requireNonNull(bytes);
        if (bytes.length < TICKET_BYTES + MIN_ACTION_BYTES || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Invalid UI request length");
        }
        var buffer = ByteBuffer.wrap(bytes);
        var ticket = new UUID(buffer.getLong(), buffer.getLong());
        byte[] action = new byte[buffer.remaining()];
        buffer.get(action);
        return new UiRequest<>(ticket, WandUiActionCodec.decode(action));
    }
}
