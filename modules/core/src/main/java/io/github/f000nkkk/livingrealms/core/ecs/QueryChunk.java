package io.github.f000nkkk.livingrealms.core.ecs;

/** Callback-scoped owner-local view of the current dense rows of one chunk. */
public final class QueryChunk {

    private final Thread owner = Thread.currentThread();
    private ArchetypeChunk chunk;
    private final SystemAccess access;

    QueryChunk(ArchetypeChunk chunk, SystemAccess access) {
        this.chunk = chunk;
        this.access = access;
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
        var current = active();
        SystemAccess.requireRead(access, component);
        return current.getByte(row, component, field);
    }

    public void setByte(int row, int component, int field, byte value) {
        var current = active();
        SystemAccess.requireWrite(access, component);
        current.setByte(row, component, field, value);
    }

    public short getShort(int row, int component, int field) {
        var current = active();
        SystemAccess.requireRead(access, component);
        return current.getShort(row, component, field);
    }

    public void setShort(int row, int component, int field, short value) {
        var current = active();
        SystemAccess.requireWrite(access, component);
        current.setShort(row, component, field, value);
    }

    public int getInt(int row, int component, int field) {
        var current = active();
        SystemAccess.requireRead(access, component);
        return current.getInt(row, component, field);
    }

    public void setInt(int row, int component, int field, int value) {
        var current = active();
        SystemAccess.requireWrite(access, component);
        current.setInt(row, component, field, value);
    }

    public long getLong(int row, int component, int field) {
        var current = active();
        SystemAccess.requireRead(access, component);
        return current.getLong(row, component, field);
    }

    public void setLong(int row, int component, int field, long value) {
        var current = active();
        SystemAccess.requireWrite(access, component);
        current.setLong(row, component, field, value);
    }

    public float getFloat(int row, int component, int field) {
        var current = active();
        SystemAccess.requireRead(access, component);
        return current.getFloat(row, component, field);
    }

    public void setFloat(int row, int component, int field, float value) {
        var current = active();
        SystemAccess.requireWrite(access, component);
        current.setFloat(row, component, field, value);
    }

    public double getDouble(int row, int component, int field) {
        var current = active();
        SystemAccess.requireRead(access, component);
        return current.getDouble(row, component, field);
    }

    public void setDouble(int row, int component, int field, double value) {
        var current = active();
        SystemAccess.requireWrite(access, component);
        current.setDouble(row, component, field, value);
    }
}
