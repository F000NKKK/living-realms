package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.CornerOrder;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Ok;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Bounded, versioned S2C state projection; no Java object serialization. */
public final class WandUiStateCodec {

    private static final int VERSION = 3;
    private static final int CREATE = 0;
    private static final int VIEW = 1;
    private static final int EDIT = 2;
    private static final int PREVIEW = 1;
    private static final int COMPLETE = 2;
    private static final int TARGET = 4;
    private static final int DRAFT = 8;
    private static final int DELETE_CONFIRMATION = 16;
    private static final int ORDER_SHIFT = 5;
    private static final int MAX_ID_BYTES = WandUiWireIds.MAX_BYTES;
    private static final int ID_BYTES = 1 + MAX_ID_BYTES;
    private static final int UUID_BYTES = 2 * Long.BYTES;
    private static final int BOUNDS_BYTES = 6 * Integer.BYTES;
    private static final int HEADER_BYTES = 1 + UUID_BYTES + 1;
    private static final int REVISION_BYTES = 3 * Long.BYTES;
    public static final int MAX_CATALOG_ENTRIES = 32;
    public static final int MAX_BYTES = 1 + UUID_BYTES + 1 + 2 * ID_BYTES
            + 1 + MAX_CATALOG_ENTRIES * ID_BYTES + 1 + MAX_CATALOG_ENTRIES * (ID_BYTES + 1)
            + 1 + BOUNDS_BYTES + UUID_BYTES + ID_BYTES + BOUNDS_BYTES + 3 * Long.BYTES
            + ID_BYTES + BOUNDS_BYTES;

    private WandUiStateCodec() {}

    public static byte[] encode(WandUiState state) {
        requireNonNull(state);
        return encodeResult(state).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    public static Result<byte[], UiError> encodeResult(WandUiState state) {
        requireNonNull(state);
        return encodedSize(state).map(size -> {
            var buffer = ByteBuffer.allocate(size);
            write(buffer, state);
            return buffer.array();
        });
    }

    static Result<Integer, UiError> encodedSize(WandUiState state) {
        if (state.types().size() > MAX_CATALOG_ENTRIES || state.layers().size() > MAX_CATALOG_ENTRIES) {
            return err(UiError.PACKET_CATALOG);
        }
        if (!validFlags(flags(state), state.mode())) {
            return err(UiError.PACKET_FLAGS);
        }
        int dimensionLength = WandUiWireIds.length(state.dimension());
        int selectedLength = WandUiWireIds.length(state.selectedType());
        int longestId = Math.max(dimensionLength, selectedLength);
        // Header, two ID length prefixes, both catalog counters, and the flags byte.
        int size = HEADER_BYTES + 5 + dimensionLength + selectedLength;
        for (var type : state.types()) {
            int length = WandUiWireIds.length(type);
            longestId = Math.max(longestId, length);
            size += 1 + length;
        }
        for (var layer : state.layers()) {
            int length = WandUiWireIds.length(layer.id());
            longestId = Math.max(longestId, length);
            size += 2 + length;
        }
        if (state.selectionPreview().isSome()) {
            size += BOUNDS_BYTES;
        }
        if (state.target() instanceof Some<WandUiState.Target>(var target)) {
            int length = WandUiWireIds.length(target.type());
            longestId = Math.max(longestId, length);
            size += UUID_BYTES + 1 + length + BOUNDS_BYTES + REVISION_BYTES;
        }
        if (state.draft() instanceof Some<WandUiState.Draft>(var draft)) {
            int length = WandUiWireIds.length(draft.type());
            longestId = Math.max(longestId, length);
            size += 1 + length + BOUNDS_BYTES;
        }
        return longestId > MAX_ID_BYTES ? err(UiError.PACKET_ID) : ok(size);
    }

    static void write(ByteBuffer buffer, WandUiState state) {
        buffer.put((byte) VERSION);
        writeUuid(buffer, state.ticket());
        buffer.put((byte) switch (state.mode()) {
            case CREATE -> CREATE;
            case VIEW -> VIEW;
            case EDIT -> EDIT;
        });
        writeId(buffer, state.dimension());
        writeId(buffer, state.selectedType());
        buffer.put((byte) state.types().size());
        state.types().forEach(type -> writeId(buffer, type));
        buffer.put((byte) state.layers().size());
        for (var layer : state.layers()) {
            writeId(buffer, layer.id());
            buffer.put((byte) (layer.visible() ? 1 : 0));
        }
        buffer.put((byte) flags(state));
        state.selectionPreview().inspect(bounds -> writeBounds(buffer, bounds));
        state.target().inspect(target -> {
            writeUuid(buffer, target.id());
            writeId(buffer, target.type());
            writeBounds(buffer, target.bounds());
            buffer.putLong(target.revision().value()).putLong(target.geometryRevision().value())
                    .putLong(target.contentRevision().value());
        });
        state.draft().inspect(draft -> {
            writeId(buffer, draft.type());
            writeBounds(buffer, draft.bounds());
        });
    }

    private static int flags(WandUiState state) {
        return (state.selectionPreview().isSome() ? PREVIEW : 0)
                | (state.selectionComplete() ? COMPLETE : 0)
                | (state.target().isSome() ? TARGET : 0)
                | (state.draft().isSome() ? DRAFT : 0)
                | (state.deleteConfirmation() ? DELETE_CONFIRMATION : 0)
                | (state.coordinateOrder().bits() << ORDER_SHIFT);
    }

    /** Compatibility bridge for Minecraft's exception-based transport. */
    public static WandUiState decode(byte[] bytes) {
        requireNonNull(bytes);
        return decodeResult(bytes).unwrapOrElse(error -> {
            throw new IllegalArgumentException(error.descriptor().code().value());
        });
    }

    /** Reject malformed server state with Foundation error data, not a Throwable. */
    public static Result<WandUiState, UiError> decodeResult(byte[] bytes) {
        if (bytes == null) {
            return err(UiError.PACKET_LENGTH);
        }
        return decodeResult(bytes, 0);
    }

    /** The envelope passes its validated offset; no nested byte-array copy. */
    static Result<WandUiState, UiError> decodeResult(byte[] bytes, int offset) {
        int length = bytes.length - offset;
        if (length < HEADER_BYTES || length > MAX_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        var buffer = ByteBuffer.wrap(bytes, offset, length);
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            return err(UiError.PACKET_VERSION);
        }
        var ticket = readUuid(buffer);
        Option<RealmWandMode> mode = switch (Byte.toUnsignedInt(buffer.get())) {
            case CREATE -> some(RealmWandMode.CREATE);
            case VIEW -> some(RealmWandMode.VIEW);
            case EDIT -> some(RealmWandMode.EDIT);
            default -> none();
        };
        if (mode.isNone()) {
            return err(UiError.PACKET_TAG);
        }
        var selectedMode = mode.unwrapOr(RealmWandMode.CREATE);
        var dimension = readId(buffer);
        if (dimension instanceof Err<NamespacedId, UiError> failure) {
            return err(failure.error());
        }
        var selectedType = readId(buffer);
        if (selectedType instanceof Err<NamespacedId, UiError> failure) {
            return err(failure.error());
        }
        if (!buffer.hasRemaining()) {
            return err(UiError.PACKET_LENGTH);
        }
        int typeCount = Byte.toUnsignedInt(buffer.get());
        if (typeCount > MAX_CATALOG_ENTRIES) {
            return err(UiError.PACKET_CATALOG);
        }
        var types = new ArrayList<NamespacedId>(typeCount);
        for (int i = 0; i < typeCount; i++) {
            var id = readId(buffer);
            if (id instanceof Err<NamespacedId, UiError> failure) {
                return err(failure.error());
            }
            types.add(((Ok<NamespacedId, UiError>) id).value());
        }
        if (!buffer.hasRemaining()) {
            return err(UiError.PACKET_LENGTH);
        }
        int layerCount = Byte.toUnsignedInt(buffer.get());
        if (layerCount > MAX_CATALOG_ENTRIES) {
            return err(UiError.PACKET_CATALOG);
        }
        var layers = new ArrayList<WandUiState.Layer>(layerCount);
        for (int i = 0; i < layerCount; i++) {
            var id = readId(buffer);
            if (id instanceof Err<NamespacedId, UiError> failure) {
                return err(failure.error());
            }
            if (!buffer.hasRemaining()) {
                return err(UiError.PACKET_LENGTH);
            }
            int visibility = Byte.toUnsignedInt(buffer.get());
            if (visibility > 1) {
                return err(UiError.PACKET_TAG);
            }
            layers.add(new WandUiState.Layer(((Ok<NamespacedId, UiError>) id).value(), visibility == 1));
        }
        if (!buffer.hasRemaining()) {
            return err(UiError.PACKET_LENGTH);
        }
        int flags = Byte.toUnsignedInt(buffer.get());
        if (!validFlags(flags, selectedMode)) {
            return err(UiError.PACKET_FLAGS);
        }
        if (has(flags, DELETE_CONFIRMATION) && (selectedMode != RealmWandMode.VIEW
                || !has(flags, TARGET) || has(flags, DRAFT))) {
            return err(UiError.PACKET_FLAGS);
        }
        Option<Cuboid> preview = none();
        if (has(flags, PREVIEW)) {
            var bounds = readBounds(buffer);
            if (bounds instanceof Err<Cuboid, UiError> failure) {
                return err(failure.error());
            }
            preview = some(((Ok<Cuboid, UiError>) bounds).value());
        }
        Option<WandUiState.Target> target = none();
        if (has(flags, TARGET)) {
            var value = readTarget(buffer);
            if (value instanceof Err<WandUiState.Target, UiError> failure) {
                return err(failure.error());
            }
            target = some(((Ok<WandUiState.Target, UiError>) value).value());
        }
        Option<WandUiState.Draft> draft = none();
        if (has(flags, DRAFT)) {
            var id = readId(buffer);
            if (id instanceof Err<NamespacedId, UiError> failure) {
                return err(failure.error());
            }
            var bounds = readBounds(buffer);
            if (bounds instanceof Err<Cuboid, UiError> failure) {
                return err(failure.error());
            }
            draft = some(new WandUiState.Draft(((Ok<NamespacedId, UiError>) id).value(),
                    ((Ok<Cuboid, UiError>) bounds).value()));
        }
        if (buffer.hasRemaining()) {
            return err(UiError.PACKET_LENGTH);
        }
        return ok(new WandUiState(ticket, ((Ok<NamespacedId, UiError>) dimension).value(), selectedMode,
                ((Ok<NamespacedId, UiError>) selectedType).value(), types, layers,
                preview, has(flags, COMPLETE), target, draft, has(flags, DELETE_CONFIRMATION),
                CornerOrder.fromLowBits(flags >>> ORDER_SHIFT)));
    }

    private static Result<WandUiState.Target, UiError> readTarget(ByteBuffer buffer) {
        if (buffer.remaining() < UUID_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        var id = readUuid(buffer);
        var type = readId(buffer);
        if (type instanceof Err<NamespacedId, UiError> failure) {
            return err(failure.error());
        }
        var bounds = readBounds(buffer);
        if (bounds instanceof Err<Cuboid, UiError> failure) {
            return err(failure.error());
        }
        if (buffer.remaining() < REVISION_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        long revision = buffer.getLong();
        long geometry = buffer.getLong();
        long content = buffer.getLong();
        // One sign test validates all three before constructing trusted revision values.
        if ((revision | geometry | content) < 0) {
            return err(UiError.PACKET_REVISION);
        }
        return ok(new WandUiState.Target(id, ((Ok<NamespacedId, UiError>) type).value(),
                ((Ok<Cuboid, UiError>) bounds).value(), new Revision(revision),
                new Revision(geometry), new Revision(content)));
    }

    private static boolean has(int flags, int bit) {
        return (flags & bit) != 0;
    }

    private static boolean validFlags(int flags, RealmWandMode mode) {
        if ((has(flags, COMPLETE) && !has(flags, PREVIEW))
                || (has(flags, DRAFT) && !has(flags, TARGET))) {
            return false;
        }
        if ((flags >>> ORDER_SHIFT) == 0) {
            return true;
        }
        return switch (mode) {
            case CREATE -> has(flags, COMPLETE);
            case EDIT -> has(flags, DRAFT);
            case VIEW -> false;
        };
    }

    private static void writeId(ByteBuffer buffer, NamespacedId id) {
        buffer.put((byte) WandUiWireIds.length(id));
        WandUiWireIds.write(buffer, id);
    }

    private static Result<NamespacedId, UiError> readId(ByteBuffer buffer) {
        if (!buffer.hasRemaining()) {
            return err(UiError.PACKET_LENGTH);
        }
        int count = Byte.toUnsignedInt(buffer.get());
        if (buffer.remaining() < count) {
            return err(UiError.PACKET_LENGTH);
        }
        int offset = buffer.position();
        var value = new String(buffer.array(), offset, count, StandardCharsets.US_ASCII);
        buffer.position(offset + count);
        return NamespacedId.parse(value).mapErr(error -> UiError.PACKET_ID);
    }

    private static void writeUuid(ByteBuffer buffer, UUID id) {
        buffer.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(ByteBuffer buffer) {
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static void writeBounds(ByteBuffer buffer, Cuboid bounds) {
        writePoint(buffer, bounds.min());
        writePoint(buffer, bounds.max());
    }

    private static Result<Cuboid, UiError> readBounds(ByteBuffer buffer) {
        if (buffer.remaining() < BOUNDS_BYTES) {
            return err(UiError.PACKET_LENGTH);
        }
        var min = readPoint(buffer);
        var max = readPoint(buffer);
        if (min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
            return err(UiError.PACKET_BOUNDS);
        }
        return ok(new Cuboid(min, max));
    }

    private static void writePoint(ByteBuffer buffer, BlockPoint point) {
        buffer.putInt(point.x()).putInt(point.y()).putInt(point.z());
    }

    private static BlockPoint readPoint(ByteBuffer buffer) {
        return new BlockPoint(buffer.getInt(), buffer.getInt(), buffer.getInt());
    }
}
