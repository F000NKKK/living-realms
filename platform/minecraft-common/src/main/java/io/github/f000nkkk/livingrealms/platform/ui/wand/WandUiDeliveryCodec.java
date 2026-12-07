package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

import static java.util.Objects.requireNonNull;

/** A distinct delivery envelope; the nested state uses the explicitly versioned state codec. */
public final class WandUiDeliveryCodec {

    private static final int PREFIX_BYTES = 2 + 2 * Long.BYTES;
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
        var state = WandUiStateCodec.encode(delivery.state());
        var bytes = new byte[PREFIX_BYTES + (delivery.feedback().isSome() ? TICKET_BYTES : 0) + state.length];
        var buffer = ByteBuffer.wrap(bytes).put((byte) switch (delivery.kind()) {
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
        buffer.put(state);
        return bytes;
    }

    public static WandUiDelivery decode(byte[] bytes) {
        requireNonNull(bytes);
        if (bytes.length <= PREFIX_BYTES || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Invalid wand delivery length");
        }
        var kind = switch (Byte.toUnsignedInt(bytes[0])) {
            case OPEN -> WandUiDelivery.Kind.OPEN;
            case REFRESH -> WandUiDelivery.Kind.REFRESH;
            case HUD_OPEN -> WandUiDelivery.Kind.HUD_OPEN;
            case ADVANCED_OPEN -> WandUiDelivery.Kind.ADVANCED_OPEN;
            default -> throw new IllegalArgumentException("Invalid wand delivery kind");
        };
        var buffer = ByteBuffer.wrap(bytes);
        buffer.get(); // Opening/refresh tag was validated above.
        var session = new UUID(buffer.getLong(), buffer.getLong());
        int tag = Byte.toUnsignedInt(buffer.get());
        Option<UiActionFeedback> feedback = none();
        if (tag != NO_FEEDBACK) {
            var outcome = switch (tag) {
                case ACCEPTED -> UiActionFeedback.Outcome.ACCEPTED;
                case REJECTED -> UiActionFeedback.Outcome.REJECTED;
                case STALE -> UiActionFeedback.Outcome.STALE;
                case FAILED -> UiActionFeedback.Outcome.FAILED;
                default -> throw new IllegalArgumentException("Invalid wand feedback tag");
            };
            if (buffer.remaining() <= TICKET_BYTES) {
                throw new IllegalArgumentException("Missing wand feedback ticket or state");
            }
            feedback = some(new UiActionFeedback(new UUID(buffer.getLong(), buffer.getLong()), outcome));
        }
        return new WandUiDelivery(kind, session,
                WandUiStateCodec.decode(Arrays.copyOfRange(bytes, buffer.position(), bytes.length)), feedback);
    }
}
