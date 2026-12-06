package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Confined dense SoA records. Handles belong to this storage instance only. */
public final class GenerationalComponentStorage {

    private static final int SLOT_COLUMNS = 3;
    private static final int SPARSE_COLUMN = SLOT_COLUMNS;
    private static final int DENSE_COLUMN = SPARSE_COLUMN + 1;
    private static final int FIRST_FIELD = DENSE_COLUMN + 1;

    private final GenerationalSlots slots;
    private final PrimitiveSparseSet members;
    private final ArenaColumns columns;
    private final List<ArenaColumnType> types;

    private GenerationalComponentStorage(ArenaColumns columns, List<ArenaColumnType> types) {
        this.columns = columns;
        this.types = types;
        slots = new GenerationalSlots(columns, Integer.MAX_VALUE);
        members = new PrimitiveSparseSet(columns.ints(SPARSE_COLUMN), columns.ints(DENSE_COLUMN));
    }

    /** All metadata and component fields are admitted as one arena batch. */
    public static Result<GenerationalComponentStorage, ScratchError> allocate(
            ArenaStorage arena, int capacity, List<ArenaColumnType> fields) {
        requireNonNull(arena);
        var types = List.copyOf(fields);
        if (capacity <= 0) {
            return err(new InvalidScratchRequest(capacity, Integer.BYTES));
        }
        var layout = new ArrayList<ArenaColumnRequest>();
        layout.add(new ArenaColumnRequest(ArenaColumnType.INT, capacity));
        layout.add(new ArenaColumnRequest(ArenaColumnType.INT, capacity));
        layout.add(new ArenaColumnRequest(ArenaColumnType.BYTE, capacity));
        layout.add(new ArenaColumnRequest(ArenaColumnType.INT, capacity));
        layout.add(new ArenaColumnRequest(ArenaColumnType.INT, capacity));
        for (var type : types) {
            layout.add(new ArenaColumnRequest(type, capacity));
        }
        return arena.allocateBatch(layout).map(columns -> new GenerationalComponentStorage(columns, types));
    }

    public int capacity() {
        return slots.capacity();
    }

    public int size() {
        return slots.liveCount();
    }

    public int fieldCount() {
        return types.size();
    }

    public ArenaColumnType fieldType(int field) {
        return types.get(field);
    }

    public long byteSize() {
        long bytes = slots.byteSize() + members.byteSize();
        for (var type : types) {
            bytes += (long) capacity() * type.elementBytes();
        }
        return bytes;
    }

    public boolean isLive(long handle) {
        return slots.isLive(handle);
    }

    public long tryAcquire() {
        long handle = slots.tryAcquire();
        if (handle == GenerationalSlots.NO_HANDLE) {
            return handle;
        }
        int row = members.tryAdd((int) handle);
        for (int field = 0; field < fieldCount(); field++) {
            clearField(field, row);
        }
        return handle;
    }

    /** Dense row indices are transient and invalidated by structural mutation. */
    public int denseIndex(long handle) {
        if (!slots.isLive(handle)) {
            throw new IllegalArgumentException("Component handle is not live");
        }
        return members.indexOf((int) handle);
    }

    public int entityIndexAt(int row) {
        return members.entityAt(row);
    }

    public boolean release(long handle) {
        if (!slots.isLive(handle)) {
            return false;
        }
        int row = members.indexOf((int) handle);
        int last = members.size() - 1;
        for (int field = 0; field < fieldCount(); field++) {
            moveField(field, last, row);
        }
        members.remove((int) handle);
        return slots.release(handle);
    }

    private int fieldIndex(int field, ArenaColumnType expected) {
        if (types.get(checkIndex(field, fieldCount())) != expected) {
            throw new IllegalArgumentException("Component field type mismatch");
        }
        return FIRST_FIELD + field;
    }

    private void clearField(int field, int row) {
        int column = FIRST_FIELD + field;
        switch (types.get(field)) {
            case BYTE -> columns.bytes(column).set(row, (byte) 0);
            case SHORT -> columns.shorts(column).set(row, (short) 0);
            case INT -> columns.ints(column).set(row, 0);
            case LONG -> columns.longs(column).set(row, 0L);
            case FLOAT -> columns.floats(column).set(row, 0.0f);
            case DOUBLE -> columns.doubles(column).set(row, 0.0);
        }
    }

    private void moveField(int field, int source, int destination) {
        int column = FIRST_FIELD + field;
        switch (types.get(field)) {
            case BYTE -> columns.bytes(column).set(destination, columns.bytes(column).get(source));
            case SHORT -> columns.shorts(column).set(destination, columns.shorts(column).get(source));
            case INT -> columns.ints(column).set(destination, columns.ints(column).get(source));
            case LONG -> columns.longs(column).set(destination, columns.longs(column).get(source));
            case FLOAT -> columns.floats(column).set(destination, columns.floats(column).get(source));
            case DOUBLE -> columns.doubles(column).set(destination, columns.doubles(column).get(source));
        }
    }

    public byte getByte(long handle, int field) {
        int row = denseIndex(handle);
        return columns.bytes(fieldIndex(field, ArenaColumnType.BYTE)).get(row);
    }

    public void setByte(long handle, int field, byte value) {
        int row = denseIndex(handle);
        columns.bytes(fieldIndex(field, ArenaColumnType.BYTE)).set(row, value);
    }

    public short getShort(long handle, int field) {
        int row = denseIndex(handle);
        return columns.shorts(fieldIndex(field, ArenaColumnType.SHORT)).get(row);
    }

    public void setShort(long handle, int field, short value) {
        int row = denseIndex(handle);
        columns.shorts(fieldIndex(field, ArenaColumnType.SHORT)).set(row, value);
    }

    public int getInt(long handle, int field) {
        int row = denseIndex(handle);
        return columns.ints(fieldIndex(field, ArenaColumnType.INT)).get(row);
    }

    public void setInt(long handle, int field, int value) {
        int row = denseIndex(handle);
        columns.ints(fieldIndex(field, ArenaColumnType.INT)).set(row, value);
    }

    public long getLong(long handle, int field) {
        int row = denseIndex(handle);
        return columns.longs(fieldIndex(field, ArenaColumnType.LONG)).get(row);
    }

    public void setLong(long handle, int field, long value) {
        int row = denseIndex(handle);
        columns.longs(fieldIndex(field, ArenaColumnType.LONG)).set(row, value);
    }

    public float getFloat(long handle, int field) {
        int row = denseIndex(handle);
        return columns.floats(fieldIndex(field, ArenaColumnType.FLOAT)).get(row);
    }

    public void setFloat(long handle, int field, float value) {
        int row = denseIndex(handle);
        columns.floats(fieldIndex(field, ArenaColumnType.FLOAT)).set(row, value);
    }

    public double getDouble(long handle, int field) {
        int row = denseIndex(handle);
        return columns.doubles(fieldIndex(field, ArenaColumnType.DOUBLE)).get(row);
    }

    public void setDouble(long handle, int field, double value) {
        int row = denseIndex(handle);
        columns.doubles(fieldIndex(field, ArenaColumnType.DOUBLE)).set(row, value);
    }
}
