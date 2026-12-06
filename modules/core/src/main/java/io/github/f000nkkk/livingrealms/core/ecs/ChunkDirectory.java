package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.Map;
import java.util.Collection;

import static java.util.Objects.requireNonNull;

/** Active-only directory with bounded membership and non-reused integer IDs. */
final class ChunkDirectory<T> {

    private final Map<Integer, T> active = new HashMap<>();
    private final int limit;
    private long nextId;

    ChunkDirectory(int limit) {
        this(limit, 0);
    }

    /** Package-local seam for testing ID exhaustion without billions of admissions. */
    ChunkDirectory(int limit, long firstId) {
        if (limit <= 0) {
            throw new IllegalArgumentException("Chunk limit must be positive");
        }
        this.limit = limit;
        nextId = firstId;
    }

    int size() {
        return active.size();
    }

    boolean canAdd() {
        return active.size() < limit && nextId <= Integer.MAX_VALUE;
    }

    int nextId() {
        if (!canAdd()) {
            throw new IllegalStateException("Chunk directory exhausted");
        }
        return (int) nextId;
    }

    void add(T value) {
        int id = nextId();
        active.put(id, requireNonNull(value));
        nextId++;
    }

    T find(int id) {
        return active.get(id);
    }

    T require(int id) {
        if (id < 0 || id >= nextId) {
            throw new IndexOutOfBoundsException(id);
        }
        T value = find(id);
        if (value == null) {
            throw new IllegalArgumentException("Unknown or reclaimed chunk");
        }
        return value;
    }

    void remove(int id) {
        active.remove(id);
    }

    Collection<T> values() {
        return active.values();
    }

    void clear() {
        active.clear();
    }
}
