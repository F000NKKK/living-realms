package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Collection;
import java.util.function.Predicate;

import static java.util.Objects.requireNonNull;

/** Active-only directory with bounded membership and non-reused integer IDs. */
final class ChunkDirectory<T> {

    private final Map<Integer, T> active = new HashMap<>();
    private final int limit;
    private long nextId;
    private long revision;
    private static final int NO_CACHED_ID = -1;
    private int cachedId = NO_CACHED_ID;
    private T cachedValue;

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
        revision++;
    }

    T find(int id) {
        // Consecutive field reads in the same chunk avoid Integer boxing.
        if (cachedId == id) {
            return cachedValue;
        }
        T value = active.get(id);
        if (value != null) {
            cachedId = id;
            cachedValue = value;
        }
        return value;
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
        if (active.remove(id) != null) {
            if (cachedId == id) {
                cachedId = NO_CACHED_ID;
                cachedValue = null;
            }
            revision++;
        }
    }

    Collection<T> values() {
        return active.values();
    }

    long revision() {
        return revision;
    }

    /** Snapshot of active IDs only; no references to reclaimed values are retained. */
    int[] matchingIds(Predicate<? super T> predicate) {
        requireNonNull(predicate);
        int[] ids = new int[active.size()];
        int count = 0;
        for (var entry : active.entrySet()) {
            if (predicate.test(entry.getValue())) {
                ids[count++] = entry.getKey();
            }
        }
        return count == ids.length ? ids : Arrays.copyOf(ids, count);
    }

    void clear() {
        if (!active.isEmpty()) {
            active.clear();
            cachedId = NO_CACHED_ID;
            cachedValue = null;
            revision++;
        }
    }
}
