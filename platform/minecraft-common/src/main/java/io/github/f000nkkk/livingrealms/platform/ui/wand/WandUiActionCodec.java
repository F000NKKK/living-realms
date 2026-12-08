package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

import static java.util.Objects.requireNonNull;

/** Versioned, bounded C2S intent format. Decoding alone grants no authority. */
public final class WandUiActionCodec {

    private static final int VERSION = 1;
    private static final int HEADER_BYTES = 2;
    private static final int MAX_ID_BYTES = WandUiWireIds.MAX_BYTES;
    private static final int TARGET_BYTES = 3 * Long.BYTES;
    public static final int MAX_BYTES = HEADER_BYTES + MAX_ID_BYTES;

    private static final int OPEN = 0;
    private static final int CREATE = 1;
    private static final int CLEAR_SELECTION = 2;
    private static final int CLEAR_TARGET = 3;
    private static final int RESET_LAYERS = 4;
    private static final int MODE_CREATE = 5;
    private static final int MODE_VIEW = 6;
    private static final int MODE_EDIT = 7;
    private static final int TYPE = 8;
    private static final int DRAFT_TYPE = 9;
    private static final int SHOW_LAYER = 10;
    private static final int HIDE_LAYER = 11;
    private static final int INSPECT = 12;
    private static final int BEGIN_EDIT = 13;
    private static final int CANCEL_EDIT = 14;
    private static final int CONFIRM_EDIT = 15;
    private static final int REFRESH = 16;
    private static final int REQUEST_DELETE = 17;
    private static final int DELETE = 18;
    private static final int CLOSE = 19;
    private static final int HELLO = 20;
    private static final int RECOVER = 21;
    private static final int HUD_OPEN = 22;
    private static final int ADVANCED_OPEN = 23;
    private static final int CAPTURE_SAMPLE = 24;
    private static final int COORDINATES = 25;
    private static final int COORDINATE_BYTES = 6 * Integer.BYTES;

    private WandUiActionCodec() {}

    public static byte[] encode(WandUiAction action) {
        requireNonNull(action);
        return encodeResult(action).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    public static Result<byte[], UiError> encodeResult(WandUiAction action) {
        requireNonNull(action);
        return encodedSize(action).map(size -> {
            var buffer = ByteBuffer.allocate(size);
            write(buffer, action);
            return buffer.array();
        });
    }

    static Result<Integer, UiError> encodedSize(WandUiAction action) {
        int payload = switch (action) {
            case WandUiAction.Simple ignored -> 0;
            case WandUiAction.Mode ignored -> 0;
            case WandUiAction.Type type -> WandUiWireIds.length(type.id());
            case WandUiAction.Layer layer -> WandUiWireIds.length(layer.id());
            case WandUiAction.Target ignored -> TARGET_BYTES;
            case WandUiAction.Coordinates ignored -> COORDINATE_BYTES;
        };
        return payload > MAX_ID_BYTES ? err(UiError.PACKET_ID) : ok(HEADER_BYTES + payload);
    }

    static void write(ByteBuffer buffer, WandUiAction action) {
        buffer.put((byte) VERSION);
        switch (action) {
            case WandUiAction.Simple simple -> buffer.put((byte) switch (simple) {
                case OPEN -> OPEN;
                case CREATE -> CREATE;
                case CLEAR_SELECTION -> CLEAR_SELECTION;
                case CLEAR_TARGET -> CLEAR_TARGET;
                case RESET_LAYERS -> RESET_LAYERS;
                case CLOSE -> CLOSE;
                case HELLO -> HELLO;
                case RECOVER -> RECOVER;
                case HUD_OPEN -> HUD_OPEN;
                case ADVANCED_OPEN -> ADVANCED_OPEN;
            });
            case WandUiAction.Mode mode -> buffer.put((byte) switch (mode.mode()) {
                case CREATE -> MODE_CREATE;
                case VIEW -> MODE_VIEW;
                case EDIT -> MODE_EDIT;
            });
            case WandUiAction.Type type -> {
                buffer.put((byte) (type.draft() ? DRAFT_TYPE : TYPE));
                WandUiWireIds.write(buffer, type.id());
            }
            case WandUiAction.Layer layer -> {
                buffer.put((byte) (layer.visible() ? SHOW_LAYER : HIDE_LAYER));
                WandUiWireIds.write(buffer, layer.id());
            }
            case WandUiAction.Coordinates coordinates -> {
                buffer.put((byte) COORDINATES);
                writePoint(buffer, coordinates.first());
                writePoint(buffer, coordinates.second());
            }
            case WandUiAction.Target target -> {
                buffer.put((byte) switch (target.operation()) {
                    case INSPECT -> INSPECT;
                    case BEGIN_EDIT -> BEGIN_EDIT;
                    case CANCEL_EDIT -> CANCEL_EDIT;
                    case CONFIRM_EDIT -> CONFIRM_EDIT;
                    case REFRESH -> REFRESH;
                    case REQUEST_DELETE -> REQUEST_DELETE;
                    case DELETE -> DELETE;
                    case CAPTURE_SAMPLE -> CAPTURE_SAMPLE;
                });
                buffer.putLong(target.id().getMostSignificantBits());
                buffer.putLong(target.id().getLeastSignificantBits());
                buffer.putLong(target.expectedRevision().value());
            }
        }
    }

    /** Compatibility bridge for Minecraft's exception-based StreamCodec boundary. */
    public static WandUiAction decode(byte[] bytes) {
        requireNonNull(bytes);
        return decodeResult(bytes).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    /** Untrusted input: malformed packets return error data without creating a Throwable. */
    public static Result<WandUiAction, UiError> decodeResult(byte[] bytes) {
        if (bytes == null) {
            return err(UiError.PACKET_LENGTH);
        }
        return decodeResult(bytes, 0);
    }

    /** Decode an action in its enclosing request array without copying the nested bytes. */
    static Result<WandUiAction, UiError> decodeResult(byte[] bytes, int offset) {
        int length = bytes.length - offset;
        if (length < HEADER_BYTES || length > MAX_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        if (Byte.toUnsignedInt(bytes[offset]) != VERSION) {
            return err(UiError.PACKET_VERSION);
        }
        int tag = Byte.toUnsignedInt(bytes[offset + 1]);
        int payloadOffset = offset + HEADER_BYTES;
        int payloadLength = length - HEADER_BYTES;
        return switch (tag) {
            case OPEN -> fixed(WandUiAction.Simple.OPEN, payloadLength);
            case CREATE -> fixed(WandUiAction.Simple.CREATE, payloadLength);
            case CLEAR_SELECTION -> fixed(WandUiAction.Simple.CLEAR_SELECTION, payloadLength);
            case CLEAR_TARGET -> fixed(WandUiAction.Simple.CLEAR_TARGET, payloadLength);
            case RESET_LAYERS -> fixed(WandUiAction.Simple.RESET_LAYERS, payloadLength);
            case CLOSE -> fixed(WandUiAction.Simple.CLOSE, payloadLength);
            case HELLO -> fixed(WandUiAction.Simple.HELLO, payloadLength);
            case RECOVER -> fixed(WandUiAction.Simple.RECOVER, payloadLength);
            case HUD_OPEN -> fixed(WandUiAction.Simple.HUD_OPEN, payloadLength);
            case ADVANCED_OPEN -> fixed(WandUiAction.Simple.ADVANCED_OPEN, payloadLength);
            case MODE_CREATE -> fixed(new WandUiAction.Mode(RealmWandMode.CREATE), payloadLength);
            case MODE_VIEW -> fixed(new WandUiAction.Mode(RealmWandMode.VIEW), payloadLength);
            case MODE_EDIT -> fixed(new WandUiAction.Mode(RealmWandMode.EDIT), payloadLength);
            case TYPE -> readId(bytes, payloadOffset, payloadLength).map(id -> new WandUiAction.Type(id, false));
            case DRAFT_TYPE -> readId(bytes, payloadOffset, payloadLength).map(id -> new WandUiAction.Type(id, true));
            case SHOW_LAYER -> readId(bytes, payloadOffset, payloadLength).map(id -> new WandUiAction.Layer(id, true));
            case HIDE_LAYER -> readId(bytes, payloadOffset, payloadLength).map(id -> new WandUiAction.Layer(id, false));
            case INSPECT -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.INSPECT);
            case BEGIN_EDIT -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.BEGIN_EDIT);
            case CANCEL_EDIT -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.CANCEL_EDIT);
            case CONFIRM_EDIT -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.CONFIRM_EDIT);
            case REFRESH -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.REFRESH);
            case REQUEST_DELETE -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.REQUEST_DELETE);
            case DELETE -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.DELETE);
            case CAPTURE_SAMPLE -> readTarget(bytes, payloadOffset, payloadLength, WandUiAction.Operation.CAPTURE_SAMPLE);
            case COORDINATES -> readCoordinates(bytes, payloadOffset, payloadLength);
            default -> err(UiError.PACKET_TAG);
        };
    }

    private static void writePoint(ByteBuffer buffer, BlockPoint point) {
        buffer.putInt(point.x()).putInt(point.y()).putInt(point.z());
    }

    private static BlockPoint readPoint(ByteBuffer buffer) {
        return new BlockPoint(buffer.getInt(), buffer.getInt(), buffer.getInt());
    }

    private static Result<WandUiAction, UiError> readCoordinates(byte[] bytes, int offset, int length) {
        if (length != COORDINATE_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        var buffer = ByteBuffer.wrap(bytes, offset, length);
        return ok(new WandUiAction.Coordinates(readPoint(buffer), readPoint(buffer)));
    }

    private static Result<WandUiAction, UiError> fixed(WandUiAction action, int length) {
        return length == 0 ? ok(action) : err(UiError.PACKET_LENGTH);
    }

    private static Result<NamespacedId, UiError> readId(byte[] bytes, int offset, int length) {
        return NamespacedId.parse(new String(bytes, offset, length, StandardCharsets.US_ASCII))
                .mapErr(error -> UiError.PACKET_ID);
    }

    private static Result<WandUiAction, UiError> readTarget(byte[] bytes, int offset, int length,
            WandUiAction.Operation operation) {
        if (length != TARGET_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        var buffer = ByteBuffer.wrap(bytes, offset, length);
        long high = buffer.getLong();
        long low = buffer.getLong();
        return Revision.of(buffer.getLong()).mapErr(error -> UiError.PACKET_REVISION)
                .map(revision -> new WandUiAction.Target(operation, new UUID(high, low), revision));
    }
}
