package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded, versioned S2C state projection; no Java object serialization. */
public final class WandUiStateCodec {

    private static final int VERSION = 2;
    private static final int CREATE = 0;
    private static final int VIEW = 1;
    private static final int EDIT = 2;
    private static final int PREVIEW = 1;
    private static final int COMPLETE = 2;
    private static final int TARGET = 4;
    private static final int DRAFT = 8;
    private static final int DELETE_CONFIRMATION = 16;
    private static final int FLAGS = PREVIEW | COMPLETE | TARGET | DRAFT | DELETE_CONFIRMATION;
    private static final int MAX_ID_BYTES = 255;
    private static final int ID_BYTES = 1 + MAX_ID_BYTES;
    private static final int UUID_BYTES = 2 * Long.BYTES;
    private static final int BOUNDS_BYTES = 6 * Integer.BYTES;
    public static final int MAX_CATALOG_ENTRIES = 32;
    public static final int MAX_BYTES = 1 + UUID_BYTES + 1 + 2 * ID_BYTES
            + 1 + MAX_CATALOG_ENTRIES * ID_BYTES + 1 + MAX_CATALOG_ENTRIES * (ID_BYTES + 1)
            + 1 + BOUNDS_BYTES + UUID_BYTES + ID_BYTES + BOUNDS_BYTES + 3 * Long.BYTES
            + ID_BYTES + BOUNDS_BYTES;

    private WandUiStateCodec() {}

    public static byte[] encode(WandUiState state) {
        requireNonNull(state);
        checkCount(state.types().size());
        checkCount(state.layers().size());
        var buffer = ByteBuffer.allocate(MAX_BYTES).put((byte) VERSION);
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
        int flags = (state.selectionPreview().isSome() ? PREVIEW : 0)
                | (state.selectionComplete() ? COMPLETE : 0)
                | (state.target().isSome() ? TARGET : 0)
                | (state.draft().isSome() ? DRAFT : 0)
                | (state.deleteConfirmation() ? DELETE_CONFIRMATION : 0);
        checkFlags(flags);
        buffer.put((byte) flags);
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
        return Arrays.copyOf(buffer.array(), buffer.position());
    }

    public static WandUiState decode(byte[] bytes) {
        requireNonNull(bytes);
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("UI state too large");
        }
        try {
            return read(ByteBuffer.wrap(bytes));
        } catch (BufferUnderflowException truncated) {
            throw new IllegalArgumentException("Truncated UI state", truncated);
        }
    }

    private static WandUiState read(ByteBuffer buffer) {
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            throw new IllegalArgumentException("Unsupported UI state version");
        }
        var ticket = readUuid(buffer);
        var mode = switch (Byte.toUnsignedInt(buffer.get())) {
            case CREATE -> RealmWandMode.CREATE;
            case VIEW -> RealmWandMode.VIEW;
            case EDIT -> RealmWandMode.EDIT;
            default -> throw new IllegalArgumentException("Invalid UI mode");
        };
        var dimension = readId(buffer);
        var selectedType = readId(buffer);
        int typeCount = readCount(buffer);
        var types = new ArrayList<NamespacedId>(typeCount);
        for (int i = 0; i < typeCount; i++) {
            types.add(readId(buffer));
        }
        int layerCount = readCount(buffer);
        var layers = new ArrayList<WandUiState.Layer>(layerCount);
        for (int i = 0; i < layerCount; i++) {
            var id = readId(buffer);
            boolean visible = switch (Byte.toUnsignedInt(buffer.get())) {
                case 0 -> false;
                case 1 -> true;
                default -> throw new IllegalArgumentException("Invalid layer visibility");
            };
            layers.add(new WandUiState.Layer(id, visible));
        }
        int flags = Byte.toUnsignedInt(buffer.get());
        checkFlags(flags);
        Option<Cuboid> preview = has(flags, PREVIEW) ? some(readBounds(buffer))
                : none();
        Option<WandUiState.Target> target = has(flags, TARGET) ? some(readTarget(buffer))
                : none();
        Option<WandUiState.Draft> draft = has(flags, DRAFT) ? some(new WandUiState.Draft(readId(buffer), readBounds(buffer)))
                : none();
        if (buffer.hasRemaining()) {
            throw new IllegalArgumentException("Trailing UI state bytes");
        }
        return new WandUiState(ticket, dimension, mode, selectedType, types, layers,
                preview, has(flags, COMPLETE), target, draft, has(flags, DELETE_CONFIRMATION));
    }

    private static WandUiState.Target readTarget(ByteBuffer buffer) {
        return new WandUiState.Target(readUuid(buffer), readId(buffer), readBounds(buffer),
                new Revision(buffer.getLong()), new Revision(buffer.getLong()), new Revision(buffer.getLong()));
    }

    private static boolean has(int flags, int bit) {
        return (flags & bit) != 0;
    }

    private static void checkFlags(int flags) {
        if ((flags & ~FLAGS) != 0 || (has(flags, COMPLETE) && !has(flags, PREVIEW))
                || (has(flags, DRAFT) && !has(flags, TARGET))) {
            throw new IllegalArgumentException("Invalid UI state flags");
        }
    }

    private static void checkCount(int count) {
        if (count > MAX_CATALOG_ENTRIES) {
            throw new IllegalArgumentException("UI catalog too large");
        }
    }

    private static int readCount(ByteBuffer buffer) {
        int count = Byte.toUnsignedInt(buffer.get());
        checkCount(count);
        return count;
    }

    private static void writeId(ByteBuffer buffer, NamespacedId id) {
        byte[] bytes = id.toString().getBytes(StandardCharsets.US_ASCII);
        if (bytes.length > MAX_ID_BYTES) {
            throw new IllegalArgumentException("UI identifier too long");
        }
        buffer.put((byte) bytes.length).put(bytes);
    }

    private static NamespacedId readId(ByteBuffer buffer) {
        byte[] bytes = new byte[Byte.toUnsignedInt(buffer.get())];
        buffer.get(bytes);
        return NamespacedId.parse(new String(bytes, StandardCharsets.US_ASCII))
                .unwrapOrElse(error -> { throw new IllegalArgumentException("Invalid UI identifier"); });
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

    private static Cuboid readBounds(ByteBuffer buffer) {
        return new Cuboid(readPoint(buffer), readPoint(buffer));
    }

    private static void writePoint(ByteBuffer buffer, BlockPoint point) {
        buffer.putInt(point.x()).putInt(point.y()).putInt(point.z());
    }

    private static BlockPoint readPoint(ByteBuffer buffer) {
        return new BlockPoint(buffer.getInt(), buffer.getInt(), buffer.getInt());
    }
}
