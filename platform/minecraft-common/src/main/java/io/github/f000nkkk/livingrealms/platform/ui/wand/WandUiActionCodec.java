package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Versioned, bounded C2S intent format. Decoding alone grants no authority. */
public final class WandUiActionCodec {

    private static final int VERSION = 1;
    private static final int HEADER_BYTES = 2;
    private static final int MAX_ID_BYTES = 255;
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

    private WandUiActionCodec() {}

    public static byte[] encode(WandUiAction action) {
        var buffer = ByteBuffer.allocate(MAX_BYTES).put((byte) VERSION);
        switch (requireNonNull(action)) {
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
                writeId(buffer, type.id());
            }
            case WandUiAction.Layer layer -> {
                buffer.put((byte) (layer.visible() ? SHOW_LAYER : HIDE_LAYER));
                writeId(buffer, layer.id());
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
                });
                buffer.putLong(target.id().getMostSignificantBits());
                buffer.putLong(target.id().getLeastSignificantBits());
                buffer.putLong(target.expectedRevision().value());
            }
        }
        return Arrays.copyOf(buffer.array(), buffer.position());
    }

    public static WandUiAction decode(byte[] bytes) {
        requireNonNull(bytes);
        if (bytes.length < HEADER_BYTES || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Invalid UI action length");
        }
        var buffer = ByteBuffer.wrap(bytes);
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            throw new IllegalArgumentException("Unsupported UI action version");
        }
        var action = switch (Byte.toUnsignedInt(buffer.get())) {
            case OPEN -> WandUiAction.Simple.OPEN;
            case CREATE -> WandUiAction.Simple.CREATE;
            case CLEAR_SELECTION -> WandUiAction.Simple.CLEAR_SELECTION;
            case CLEAR_TARGET -> WandUiAction.Simple.CLEAR_TARGET;
            case RESET_LAYERS -> WandUiAction.Simple.RESET_LAYERS;
            case CLOSE -> WandUiAction.Simple.CLOSE;
            case HELLO -> WandUiAction.Simple.HELLO;
            case RECOVER -> WandUiAction.Simple.RECOVER;
            case HUD_OPEN -> WandUiAction.Simple.HUD_OPEN;
            case ADVANCED_OPEN -> WandUiAction.Simple.ADVANCED_OPEN;
            case MODE_CREATE -> new WandUiAction.Mode(RealmWandMode.CREATE);
            case MODE_VIEW -> new WandUiAction.Mode(RealmWandMode.VIEW);
            case MODE_EDIT -> new WandUiAction.Mode(RealmWandMode.EDIT);
            case TYPE -> new WandUiAction.Type(readId(buffer), false);
            case DRAFT_TYPE -> new WandUiAction.Type(readId(buffer), true);
            case SHOW_LAYER -> new WandUiAction.Layer(readId(buffer), true);
            case HIDE_LAYER -> new WandUiAction.Layer(readId(buffer), false);
            case INSPECT -> readTarget(buffer, WandUiAction.Operation.INSPECT);
            case BEGIN_EDIT -> readTarget(buffer, WandUiAction.Operation.BEGIN_EDIT);
            case CANCEL_EDIT -> readTarget(buffer, WandUiAction.Operation.CANCEL_EDIT);
            case CONFIRM_EDIT -> readTarget(buffer, WandUiAction.Operation.CONFIRM_EDIT);
            case REFRESH -> readTarget(buffer, WandUiAction.Operation.REFRESH);
            case REQUEST_DELETE -> readTarget(buffer, WandUiAction.Operation.REQUEST_DELETE);
            case DELETE -> readTarget(buffer, WandUiAction.Operation.DELETE);
            default -> throw new IllegalArgumentException("Unknown UI action");
        };
        if (buffer.hasRemaining()) {
            throw new IllegalArgumentException("Trailing UI action bytes");
        }
        return action;
    }

    private static void writeId(ByteBuffer buffer, NamespacedId id) {
        byte[] bytes = id.toString().getBytes(StandardCharsets.US_ASCII);
        if (bytes.length > MAX_ID_BYTES) {
            throw new IllegalArgumentException("UI identifier too long");
        }
        buffer.put(bytes);
    }

    private static NamespacedId readId(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return NamespacedId.parse(new String(bytes, StandardCharsets.US_ASCII))
                .unwrapOrElse(error -> { throw new IllegalArgumentException("Invalid UI identifier"); });
    }

    private static WandUiAction.Target readTarget(ByteBuffer buffer, WandUiAction.Operation operation) {
        if (buffer.remaining() != TARGET_BYTES) {
            throw new IllegalArgumentException("Invalid target action length");
        }
        return new WandUiAction.Target(operation, new UUID(buffer.getLong(), buffer.getLong()),
                new Revision(buffer.getLong()));
    }
}
