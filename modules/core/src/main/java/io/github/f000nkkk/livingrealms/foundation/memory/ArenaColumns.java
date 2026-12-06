package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

/** Immutable ordered collection of borrowed column views. */
public final class ArenaColumns {

    private final List<Object> columns;

    ArenaColumns(List<Object> columns) {
        this.columns = List.copyOf(columns);
    }

    ArenaRowColumn rowColumn(int index) {
        return (ArenaRowColumn) columns.get(index);
    }

    /** Clears one element in a selected column. */
    public void clearRow(int column, int row) {
        rowColumn(column).clearRow(row);
    }

    /** Copies one element within a selected column. */
    public void moveRow(int column, int source, int destination) {
        rowColumn(column).moveRow(source, destination);
    }

    /** Copies one primitive element between same-typed arena columns, without boxing. */
    public void copyElementTo(int sourceColumn, int sourceRow,
            ArenaColumns target, int targetColumn, int targetRow) {
        rowColumn(sourceColumn).copyTo(sourceRow, target.rowColumn(targetColumn), targetRow);
    }

    public int size() {
        return columns.size();
    }

    public ByteColumn bytes(int index) {
        return (ByteColumn) columns.get(index);
    }

    public ShortColumn shorts(int index) {
        return (ShortColumn) columns.get(index);
    }

    public IntColumn ints(int index) {
        return (IntColumn) columns.get(index);
    }

    public LongColumn longs(int index) {
        return (LongColumn) columns.get(index);
    }

    public FloatColumn floats(int index) {
        return (FloatColumn) columns.get(index);
    }

    public DoubleColumn doubles(int index) {
        return (DoubleColumn) columns.get(index);
    }
}
