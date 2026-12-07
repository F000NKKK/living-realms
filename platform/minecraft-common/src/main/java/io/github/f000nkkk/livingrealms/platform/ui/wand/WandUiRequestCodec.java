package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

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
        return encodeResult(request).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    public static Result<byte[], UiError> encodeResult(UiRequest<WandUiAction> request) {
        requireNonNull(request);
        return WandUiActionCodec.encodedSize(request.action()).map(size -> {
            var buffer = ByteBuffer.allocate(TICKET_BYTES + size)
                    .putLong(request.ticket().getMostSignificantBits())
                    .putLong(request.ticket().getLeastSignificantBits());
            WandUiActionCodec.write(buffer, request.action());
            return buffer.array();
        });
    }

    /** Compatibility bridge for the Minecraft transport boundary. */
    public static UiRequest<WandUiAction> decode(byte[] bytes) {
        requireNonNull(bytes);
        return decodeResult(bytes).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    public static Result<UiRequest<WandUiAction>, UiError> decodeResult(byte[] bytes) {
        if (bytes == null || bytes.length < TICKET_BYTES + MIN_ACTION_BYTES || bytes.length > MAX_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        return WandUiActionCodec.decodeResult(bytes, TICKET_BYTES).map(action -> {
            var buffer = ByteBuffer.wrap(bytes);
            return new UiRequest<>(new UUID(buffer.getLong(), buffer.getLong()), action);
        });
    }
}
