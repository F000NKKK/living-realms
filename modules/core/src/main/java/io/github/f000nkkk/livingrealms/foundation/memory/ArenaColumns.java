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
