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
    private final ArenaRowColumn[] rowFields;

    private GenerationalComponentStorage(ArenaColumns columns, List<ArenaColumnType> types) {
        this.columns = columns;
        this.types = types;
        slots = new GenerationalSlots(columns, Integer.MAX_VALUE);
        members = new PrimitiveSparseSet(columns.ints(SPARSE_COLUMN), columns.ints(DENSE_COLUMN));
        rowFields = new ArenaRowColumn[types.size()];
        for (int field = 0; field < rowFields.length; field++) {
            rowFields[field] = columns.rowColumn(FIRST_FIELD + field);
        }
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

    public int availableCount() {
        return slots.availableCount();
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
            rowFields[field].clearRow(row);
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

    /** Returns the current packed handle of a live dense row. */
    public long handleAt(int row) {
        return slots.handleAt(members.entityAt(row));
    }

    public boolean release(long handle) {
        if (!slots.isLive(handle)) {
            return false;
        }
        int row = members.indexOf((int) handle);
        int last = members.size() - 1;
        for (int field = 0; field < fieldCount(); field++) {
            rowFields[field].moveRow(last, row);
        }
        members.remove((int) handle);
        return slots.release(handle);
    }

    /** Adds a constant to every live row in one float field; no handle lookup per row. */
    public void addFloat(int field, float delta) {
        int count = size();
        var column = columns.floats(fieldIndex(field, ArenaColumnType.FLOAT));
        for (int row = 0; row < count; row++) {
            column.set(row, column.get(row) + delta);
        }
    }

    /** Updates target from source over the current dense prefix; aliasing is supported. */
    public void addScaledFloat(int targetField, int sourceField, float scale) {
        int count = size();
        var target = columns.floats(fieldIndex(targetField, ArenaColumnType.FLOAT));
        var source = columns.floats(fieldIndex(sourceField, ArenaColumnType.FLOAT));
        for (int row = 0; row < count; row++) {
            target.set(row, target.get(row) + source.get(row) * scale);
        }
    }

    /** Sums the live prefix in dense order using double accumulation. */
    public double sumFloat(int field) {
        int count = size();
        var column = columns.floats(fieldIndex(field, ArenaColumnType.FLOAT));
        double sum = 0;
        for (int row = 0; row < count; row++) {
            sum += column.get(row);
        }
        return sum;
    }

    private int fieldIndex(int field, ArenaColumnType expected) {
        if (types.get(checkIndex(field, fieldCount())) != expected) {
            throw new IllegalArgumentException("Component field type mismatch");
        }
        return FIRST_FIELD + field;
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
