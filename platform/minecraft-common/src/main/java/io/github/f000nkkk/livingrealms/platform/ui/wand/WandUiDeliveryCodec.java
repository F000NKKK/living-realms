package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.nio.ByteBuffer;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

import static java.util.Objects.requireNonNull;

/** A distinct delivery envelope; the nested state uses the explicitly versioned state codec. */
public final class WandUiDeliveryCodec {

    private static final int PREFIX_BYTES = 2 + 3 * Long.BYTES;
    private static final int TICKET_BYTES = 2 * Long.BYTES;
    private static final int NO_FEEDBACK = 0;
    private static final int ACCEPTED = 1;
    private static final int REJECTED = 2;
    private static final int STALE = 3;
    private static final int FAILED = 4;
    private static final int REFRESH = 0;
    private static final int OPEN = 1;
    private static final int HUD_OPEN = 2;
    private static final int ADVANCED_OPEN = 3;
    public static final int MAX_BYTES = PREFIX_BYTES + TICKET_BYTES + WandUiStateCodec.MAX_BYTES;

    private WandUiDeliveryCodec() {}

    public static byte[] encode(WandUiDelivery delivery) {
        requireNonNull(delivery);
        return encodeResult(delivery).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    public static Result<byte[], UiError> encodeResult(WandUiDelivery delivery) {
        requireNonNull(delivery);
        return WandUiStateCodec.encodedSize(delivery.state()).map(size -> {
            var buffer = ByteBuffer.allocate(PREFIX_BYTES + (delivery.feedback().isSome() ? TICKET_BYTES : 0) + size);
            write(buffer, delivery);
            return buffer.array();
        });
    }

    private static void write(ByteBuffer buffer, WandUiDelivery delivery) {
        buffer.put((byte) switch (delivery.kind()) {
                    case REFRESH -> REFRESH;
                    case OPEN -> OPEN;
                    case HUD_OPEN -> HUD_OPEN;
                    case ADVANCED_OPEN -> ADVANCED_OPEN;
                })
                .putLong(delivery.session().getMostSignificantBits())
                .putLong(delivery.session().getLeastSignificantBits());
        delivery.feedback().match(result -> {
            int tag = switch (result.outcome()) {
                case ACCEPTED -> ACCEPTED;
                case REJECTED -> REJECTED;
                case STALE -> STALE;
                case FAILED -> FAILED;
            };
            buffer.put((byte) tag).putLong(result.ticket().getMostSignificantBits())
                    .putLong(result.ticket().getLeastSignificantBits());
            return true;
        }, () -> {
            buffer.put((byte) NO_FEEDBACK);
            return false;
        });
        buffer.putLong(delivery.sequence());
        WandUiStateCodec.write(buffer, delivery.state());
    }

    /** Compatibility bridge for Minecraft's exception-based transport. */
    public static WandUiDelivery decode(byte[] bytes) {
        requireNonNull(bytes);
        return decodeResult(bytes).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    public static Result<WandUiDelivery, UiError> decodeResult(byte[] bytes) {
        if (bytes == null || bytes.length <= PREFIX_BYTES || bytes.length > MAX_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        Option<WandUiDelivery.Kind> kind = switch (Byte.toUnsignedInt(bytes[0])) {
            case OPEN -> some(WandUiDelivery.Kind.OPEN);
            case REFRESH -> some(WandUiDelivery.Kind.REFRESH);
            case HUD_OPEN -> some(WandUiDelivery.Kind.HUD_OPEN);
            case ADVANCED_OPEN -> some(WandUiDelivery.Kind.ADVANCED_OPEN);
            default -> none();
        };
        if (kind.isNone()) {
            return err(UiError.PACKET_TAG);
        }
        var deliveryKind = kind.unwrapOr(WandUiDelivery.Kind.REFRESH);
        var buffer = ByteBuffer.wrap(bytes);
        buffer.get();
        var session = new UUID(buffer.getLong(), buffer.getLong());
        int tag = Byte.toUnsignedInt(buffer.get());
        Option<UiActionFeedback> feedback = none();
        if (tag != NO_FEEDBACK) {
            Option<UiActionFeedback.Outcome> outcome = switch (tag) {
                case ACCEPTED -> some(UiActionFeedback.Outcome.ACCEPTED);
                case REJECTED -> some(UiActionFeedback.Outcome.REJECTED);
                case STALE -> some(UiActionFeedback.Outcome.STALE);
                case FAILED -> some(UiActionFeedback.Outcome.FAILED);
                default -> none();
            };
            if (outcome.isNone()) {
                return err(UiError.PACKET_TAG);
            }
            if (buffer.remaining() <= TICKET_BYTES + Long.BYTES) {
                return err(UiError.PACKET_LENGTH);
            }
            if (deliveryKind != WandUiDelivery.Kind.REFRESH) {
                return err(UiError.PACKET_FLAGS);
            }
            feedback = some(new UiActionFeedback(new UUID(buffer.getLong(), buffer.getLong()),
                    outcome.unwrapOr(UiActionFeedback.Outcome.REJECTED)));
        }
        long sequence = buffer.getLong();
        if (sequence < WandUiDelivery.FIRST_SEQUENCE) {
            return err(UiError.PACKET_FLAGS);
        }
        var resultFeedback = feedback;
        return WandUiStateCodec.decodeResult(bytes, buffer.position()).map(state ->
                new WandUiDelivery(deliveryKind, session, state, resultFeedback, sequence));
    }
}
