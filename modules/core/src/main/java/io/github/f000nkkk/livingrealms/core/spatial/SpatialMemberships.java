package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Fixed per-zone rows in intrusive doubly linked buckets. Row addresses never escape the index. */
final class SpatialMemberships implements AutoCloseable {

    static final int EMPTY = -1;
    static final int ROW_BYTES = 2 * Integer.BYTES;
    static final int MAX_ZONE_CAPACITY = Integer.MAX_VALUE / ROW_BYTES / ChunkZoneIndex.MAX_ZONE_CELLS;

    private final MemoryScope scope;
    private final IntColumn previous;
    private final IntColumn next;

    private SpatialMemberships(MemoryScope scope, IntColumn previous, IntColumn next) {
        this.scope = scope;
        this.previous = previous;
        this.next = next;
    }

    static long bytes(int capacity) {
        return (long) capacity * ChunkZoneIndex.MAX_ZONE_CELLS * ROW_BYTES;
    }

    static Result<SpatialMemberships, ZoneMutationError> create(int capacity, MemoryBudget budget) {
        requireNonNull(budget);
        if (capacity <= 0 || capacity > MAX_ZONE_CAPACITY) {
            return err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        int rows = capacity * ChunkZoneIndex.MAX_ZONE_CELLS;
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateArena((int) bytes(capacity))
                    .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                    .andThen(arena -> arena.allocateIntColumn(rows)
                            .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                            .andThen(previous -> arena.allocateIntColumn(rows)
                                    .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                                    .map(next -> new SpatialMemberships(scope, previous, next))));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    /** The registry admits unique zone slots; each slot owns MAX_ZONE_CELLS rows. */
    static int row(int slot, int ordinal) {
        return slot * ChunkZoneIndex.MAX_ZONE_CELLS + ordinal;
    }

    /** Link a currently inactive row at the bucket head. */
    int add(int head, int row) {
        previous.set(row, EMPTY);
        next.set(row, head);
        if (head != EMPTY) {
            previous.set(head, row);
        }
        return row;
    }

    /** Unlink a known live row in constant time, independently of bucket occupancy. */
    int remove(int head, int row) {
        int before = previous.get(row);
        int after = next.get(row);
        if (before == EMPTY) {
            head = after;
        } else {
            next.set(before, after);
        }
        if (after != EMPTY) {
            previous.set(after, before);
        }
        return head;
    }

    static int slot(int row) {
        return row / ChunkZoneIndex.MAX_ZONE_CELLS;
    }

    int next(int row) {
        return next.get(row);
    }

    @Override
    public void close() {
        scope.close();
    }
}
