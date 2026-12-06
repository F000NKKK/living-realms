package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;

/** Cold layout metadata for one fixed-capacity SoA chunk. Column zero stores registry-local handles. */
public final class ArchetypeLayout {

    public static final int ENTITY_COLUMN = 0;
    public static final int ABSENT_COLUMN = -1;

    private final ArchetypeSignature signature;
    private final List<ArenaColumnType> columns;
    private final int[] firstColumns;
    private final long rowBytes;

    public ArchetypeLayout(ArchetypeSignature signature) {
        this.signature = requireNonNull(signature);
        firstColumns = new int[signature.catalog().size()];
        Arrays.fill(firstColumns, ABSENT_COLUMN);
        var ordered = new ArrayList<ArenaColumnType>();
        ordered.add(ArenaColumnType.LONG);
        long bytes = Long.BYTES;
        for (int i = 0; i < signature.size(); i++) {
            int ordinal = signature.ordinalAt(i);
            var schema = signature.catalog().at(ordinal).schema();
            firstColumns[ordinal] = ordered.size();
            ordered.addAll(schema.columnTypes());
            bytes += schema.rowBytes();
        }
        columns = List.copyOf(ordered);
        rowBytes = bytes;
    }

    public ArchetypeSignature signature() {
        return signature;
    }

    public List<ArenaColumnType> columnTypes() {
        return columns;
    }

    /** Sum of column widths per row, excluding inter-column alignment padding. */
    public long rowBytes() {
        return rowBytes;
    }

    /** Tags have membership but no payload column. */
    public int fieldColumn(int componentOrdinal, int fieldIndex) {
        int first = firstColumns[checkIndex(componentOrdinal, firstColumns.length)];
        if (first == ABSENT_COLUMN) {
            throw new IllegalArgumentException("Component is absent from archetype");
        }
        var schema = signature.catalog().at(componentOrdinal).schema();
        return first + checkIndex(fieldIndex, schema.fields().size());
    }

    public List<ArenaColumnRequest> requests(int capacity) {
        checkCapacity(capacity);
        return columns.stream().map(type -> new ArenaColumnRequest(type, capacity)).toList();
    }

    /** Exact aligned end offset for an arena prefix, with checked arithmetic. */
    public long endOffset(int startOffset, int capacity) {
        if (startOffset < 0) {
            throw new IllegalArgumentException("Negative arena prefix");
        }
        checkCapacity(capacity);
        long cursor = startOffset;
        for (var type : columns) {
            int width = type.elementBytes();
            cursor = Math.addExact(cursor, width - 1) & -((long) width);
            cursor = Math.addExact(cursor, (long) capacity * width);
        }
        return cursor;
    }

    public boolean fits(int startOffset, int capacity, int arenaCapacity) {
        return endOffset(startOffset, capacity) <= arenaCapacity;
    }

    private static void checkCapacity(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Chunk capacity must be positive");
        }
    }
}
