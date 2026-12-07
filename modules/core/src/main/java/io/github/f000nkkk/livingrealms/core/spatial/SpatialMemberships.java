package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Owner-confined arena of intrusive membership rows. Bucket heads are owned by the index. */
final class SpatialMemberships implements AutoCloseable {

    static final int EMPTY = -1;
    static final int ROW_BYTES = 2 * Integer.BYTES;
    static final int MAX_ZONE_CAPACITY = Integer.MAX_VALUE / ROW_BYTES / ChunkZoneIndex.MAX_ZONE_CELLS;

    private final MemoryScope scope;
    private final IntColumn slots;
    private final IntColumn next;
    private int free = EMPTY;
    private int used;

    private SpatialMemberships(MemoryScope scope, IntColumn slots, IntColumn next) {
        this.scope = scope;
        this.slots = slots;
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
                            .andThen(slots -> arena.allocateIntColumn(rows)
                                    .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                                    .map(next -> new SpatialMemberships(scope, slots, next))));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    /** Caller admits at most capacity zones, with at most MAX_ZONE_CELLS rows per zone. */
    int add(int head, int slot) {
        int row;
        if (free == EMPTY) {
            row = used++;
        } else {
            row = free;
            free = next.get(row);
        }
        slots.set(row, slot);
        next.set(row, head);
        return row;
    }

    /** Remove an existing membership and recycle its row. No allocation or list copying. */
    int remove(int head, int slot) {
        int previous = EMPTY;
        int row = head;
        while (slots.get(row) != slot) {
            previous = row;
            row = next.get(row);
        }
        int following = next.get(row);
        if (previous == EMPTY) {
            head = following;
        } else {
            next.set(previous, following);
        }
        next.set(row, free);
        free = row;
        return head;
    }

    int slot(int row) {
        return slots.get(row);
    }

    int next(int row) {
        return next.get(row);
    }

    @Override
    public void close() {
        scope.close();
    }
}
