package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumns;
import io.github.f000nkkk.livingrealms.foundation.memory.FloatKernels;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;

/** Owner-confined fixed-capacity SoA chunk. Structural mutation is package-local. */
public final class ArchetypeChunk {

    public static final int ABSENT_ROW = -1;

    private final EntityRegistry registry;
    private final ArchetypeLayout layout;
    private final ArenaColumns columns;
    private final LongColumn handles;
    private int size;

    private ArchetypeChunk(EntityRegistry registry, ArchetypeLayout layout, ArenaColumns columns) {
        this.registry = registry;
        this.layout = layout;
        this.columns = columns;
        handles = columns.longs(ArchetypeLayout.ENTITY_COLUMN);
    }

    public static Result<ArchetypeChunk, ScratchError> allocate(
            ArenaStorage arena, EntityRegistry registry, ArchetypeLayout layout, int capacity) {
        requireNonNull(arena);
        requireNonNull(registry).size();
        requireNonNull(layout);
        return arena.allocateBatch(layout.requests(capacity))
                .map(columns -> new ArchetypeChunk(registry, layout, columns));
    }

    public ArchetypeLayout layout() {
        return layout;
    }

    public int capacity() {
        return handles.length();
    }

    public int size() {
        handles.get(0);
        registry.size();
        return size;
    }

    public long handleAt(int row) {
        return handles.get(checkIndex(row, size()));
    }

    /** Local linear lookup baseline; a world location index will supply O(1) row resolution. */
    public int indexOf(long handle) {
        int count = size();
        if (!registry.isLiveLocal(handle)) {
            return ABSENT_ROW;
        }
        for (int row = 0; row < count; row++) {
            if (handles.get(row) == handle) {
                return row;
            }
        }
        return ABSENT_ROW;
    }

    /** Rejects invalid, duplicate or full admission without changing the chunk. */
    int tryAppend(long handle) {
        int count = size();
        if (!registry.isLiveLocal(handle) || count == capacity() || indexOf(handle) != ABSENT_ROW) {
            return ABSENT_ROW;
        }
        for (int column = 1; column < columns.size(); column++) {
            columns.clearRow(column, count);
        }
        handles.set(count, handle);
        size++;
        return count;
    }

    /** Removes the row, moving the last row into its place. Returns the moved handle or NO_HANDLE. */
    long removeAt(int row) {
        checkIndex(row, size());
        int last = size - 1;
        long moved = GenerationalSlots.NO_HANDLE;
        if (row != last) {
            moved = handles.get(last);
            for (int column = 0; column < columns.size(); column++) {
                columns.moveRow(column, last, row);
            }
        }
        size = last;
        return moved;
    }

    /**
     * Copies retained fields into an already admitted destination row.
     * Both rows must represent the same live entity in the same registry.
     * The coordinator is responsible for committing placement and removing the source.
     */
    void transferRetainedTo(int sourceRow, ArchetypeChunk target, int targetRow, ArchetypeTransition plan) {
        requireNonNull(target);
        requireNonNull(plan);
        long handle = handleAt(sourceRow);
        long destinationHandle = target.handleAt(targetRow);
        if (registry != target.registry || handle != destinationHandle || !registry.isLiveLocal(handle)) {
            throw new IllegalArgumentException("Transfer requires the same live entity");
        }
        if (!layout.signature().equals(plan.source().signature())
                || !target.layout.signature().equals(plan.target().signature())) {
            throw new IllegalArgumentException("Transfer plan does not match chunk layouts");
        }
        copyPayloadTo(sourceRow, target, targetRow, plan);
    }

    /** Trusted coordinator only: rows and exact layouts have been validated by the caller. */
    void copyPayloadTo(int sourceRow, ArchetypeChunk target, int targetRow, ArchetypeTransition plan) {
        for (var transfer : plan.transfers()) {
            columns.copyElementTo(transfer.sourceColumn(), sourceRow,
                    target.columns, transfer.targetColumn(), targetRow);
        }
    }

    private int fieldColumn(int row, int component, int field, ArenaColumnType expected) {
        long handle = handleAt(row);
        if (!registry.isLiveLocal(handle)) {
            throw new IllegalStateException("Chunk contains a destroyed entity");
        }
        return typedColumn(component, field, expected);
    }

    private int typedColumn(int component, int field, ArenaColumnType expected) {
        int column = layout.fieldColumn(component, field);
        if (layout.columnTypes().get(column) != expected) {
            throw new IllegalArgumentException("Component field type mismatch");
        }
        return column;
    }

    public byte getByte(int row, int component, int field) {
        return columns.bytes(fieldColumn(row, component, field, ArenaColumnType.BYTE)).get(row);
    }

    public void setByte(int row, int component, int field, byte value) {
        columns.bytes(fieldColumn(row, component, field, ArenaColumnType.BYTE)).set(row, value);
    }

    public short getShort(int row, int component, int field) {
        return columns.shorts(fieldColumn(row, component, field, ArenaColumnType.SHORT)).get(row);
    }

    public void setShort(int row, int component, int field, short value) {
        columns.shorts(fieldColumn(row, component, field, ArenaColumnType.SHORT)).set(row, value);
    }

    public int getInt(int row, int component, int field) {
        return columns.ints(fieldColumn(row, component, field, ArenaColumnType.INT)).get(row);
    }

    public void setInt(int row, int component, int field, int value) {
        columns.ints(fieldColumn(row, component, field, ArenaColumnType.INT)).set(row, value);
    }

    public long getLong(int row, int component, int field) {
        return columns.longs(fieldColumn(row, component, field, ArenaColumnType.LONG)).get(row);
    }

    public void setLong(int row, int component, int field, long value) {
        columns.longs(fieldColumn(row, component, field, ArenaColumnType.LONG)).set(row, value);
    }

    public float getFloat(int row, int component, int field) {
        return columns.floats(fieldColumn(row, component, field, ArenaColumnType.FLOAT)).get(row);
    }

    public void setFloat(int row, int component, int field, float value) {
        columns.floats(fieldColumn(row, component, field, ArenaColumnType.FLOAT)).set(row, value);
    }

    // Only the frozen query traversal calls these bulk paths. The ECS owns
    // the dense live prefix and no column or segment is returned to a caller.
    void addFloats(FloatKernels kernels, int component, int field, float delta) {
        int count = size();
        columns.addFloats(kernels, typedColumn(component, field, ArenaColumnType.FLOAT), count, delta);
    }

    void addScaledFloats(FloatKernels kernels, int targetComponent, int targetField, int sourceComponent, int sourceField, float scale) {
        int count = size();
        int target = typedColumn(targetComponent, targetField, ArenaColumnType.FLOAT);
        int source = typedColumn(sourceComponent, sourceField, ArenaColumnType.FLOAT);
        columns.addScaledFloats(kernels, target, source, count, scale);
    }

    double sumFloats(int component, int field) {
        int count = size();
        return columns.sumFloats(typedColumn(component, field, ArenaColumnType.FLOAT), count);
    }

    public double getDouble(int row, int component, int field) {
        return columns.doubles(fieldColumn(row, component, field, ArenaColumnType.DOUBLE)).get(row);
    }

    public void setDouble(int row, int component, int field, double value) {
        columns.doubles(fieldColumn(row, component, field, ArenaColumnType.DOUBLE)).set(row, value);
    }
}
