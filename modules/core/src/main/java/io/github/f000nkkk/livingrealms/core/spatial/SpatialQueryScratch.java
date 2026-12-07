package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveIntList;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveSparseSet;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Bounded, owner-confined reusable zone slots and query deduplication. No handles escape. */
final class SpatialQueryScratch implements AutoCloseable {

    static final int BYTES_PER_ZONE = 3 * Integer.BYTES;
    static final int MAX_CAPACITY = Integer.MAX_VALUE / BYTES_PER_ZONE;

    private final MemoryScope scope;
    private final PrimitiveIntList free;
    private final PrimitiveSparseSet visited;

    private SpatialQueryScratch(MemoryScope scope, PrimitiveIntList free, PrimitiveSparseSet visited) {
        this.scope = scope;
        this.free = free;
        this.visited = visited;
        for (int slot = free.capacity() - 1; slot >= 0; slot--) {
            free.tryAdd(slot);
        }
    }

    static Result<SpatialQueryScratch, ZoneMutationError> create(int capacity, MemoryBudget budget) {
        requireNonNull(budget);
        if (capacity <= 0 || capacity > MAX_CAPACITY) {
            return err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateArena(capacity * BYTES_PER_ZONE)
                    .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                    .andThen(arena -> PrimitiveIntList.allocate(arena, capacity)
                            .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                            .andThen(free -> PrimitiveSparseSet.allocate(arena, capacity, capacity)
                                    .mapErr(error -> ZoneMutationError.CAPACITY_EXCEEDED)
                                    .map(visited -> new SpatialQueryScratch(scope, free, visited))));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    /** Registry admission guarantees a free slot; the slot is private to the index. */
    int acquire() {
        return free.removeLast();
    }

    void release(int slot) {
        free.tryAdd(slot);
    }

    void begin() {
        visited.clear();
    }

    boolean firstVisit(int slot) {
        int before = visited.size();
        visited.tryAdd(slot);
        return visited.size() != before;
    }

    @Override
    public void close() {
        scope.close();
    }
}
