package io.github.f000nkkk.livingrealms.core.ecs;

/** Callback-scoped owner-local view of the current dense rows of one chunk. */
public final class QueryChunk {

    private final Thread owner = Thread.currentThread();
    private ArchetypeChunk chunk;

    QueryChunk(ArchetypeChunk chunk) {
        this.chunk = chunk;
    }

    void invalidate() {
        chunk = null;
    }

    private ArchetypeChunk active() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
        if (chunk == null) {
            throw new IllegalStateException("Query chunk view has expired");
        }
        return chunk;
    }

    public ArchetypeSignature signature() {
        return active().layout().signature();
    }

    public int size() {
        return active().size();
    }

    public long handleAt(int row) {
        return active().handleAt(row);
    }

    public byte getByte(int row, int component, int field) {
        return active().getByte(row, component, field);
    }

    public void setByte(int row, int component, int field, byte value) {
        active().setByte(row, component, field, value);
    }

    public short getShort(int row, int component, int field) {
        return active().getShort(row, component, field);
    }

    public void setShort(int row, int component, int field, short value) {
        active().setShort(row, component, field, value);
    }

    public int getInt(int row, int component, int field) {
        return active().getInt(row, component, field);
    }

    public void setInt(int row, int component, int field, int value) {
        active().setInt(row, component, field, value);
    }

    public long getLong(int row, int component, int field) {
        return active().getLong(row, component, field);
    }

    public void setLong(int row, int component, int field, long value) {
        active().setLong(row, component, field, value);
    }

    public float getFloat(int row, int component, int field) {
        return active().getFloat(row, component, field);
    }

    public void setFloat(int row, int component, int field, float value) {
        active().setFloat(row, component, field, value);
    }

    public double getDouble(int row, int component, int field) {
        return active().getDouble(row, component, field);
    }

    public void setDouble(int row, int component, int field, double value) {
        active().setDouble(row, component, field, value);
    }
}
