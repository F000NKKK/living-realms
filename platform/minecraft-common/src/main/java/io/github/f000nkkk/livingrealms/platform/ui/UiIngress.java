package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumns;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveLongIntHashMap;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Owner-thread per-tick admission budget, with reusable LRMS storage and full UUID equality. */
public final class UiIngress implements AutoCloseable {

    public static final int MAX_CAPACITY = 1 << 20;
    private static final int EMPTY = -1;
    private static final int HASH_ROTATION = Long.SIZE / 2;
    private static final int ROW_BYTES = 2 * Long.BYTES + Integer.BYTES;
    private static final int MAP_SLOT_BYTES = Long.BYTES + Integer.BYTES + Byte.BYTES;
    private static final int ALIGNMENT_SLACK = Long.BYTES - 1;

    private final Thread owner = Thread.currentThread();
    private final MemoryScope scope;
    private final int capacity;
    private final LongColumn highBits;
    private final LongColumn lowBits;
    private final IntColumn next;
    private final PrimitiveLongIntHashMap heads;
    private int size;
    private boolean closed;

    private UiIngress(MemoryScope scope, int capacity, ArenaColumns columns, PrimitiveLongIntHashMap heads) {
        this.scope = scope;
        this.capacity = capacity;
        this.highBits = columns.longs(0);
        this.lowBits = columns.longs(1);
        this.next = columns.ints(2);
        this.heads = heads;
    }

    /** One bounded arena for the whole server lifetime; failure does not retain a reservation. */
    public static Result<UiIngress, UiError> create(int capacity, MemoryBudget budget) {
        requireNonNull(budget);
        if (capacity <= 0 || capacity > MAX_CAPACITY) {
            return err(UiError.INGRESS_CAPACITY);
        }
        int slots = Integer.highestOneBit(capacity * 2 - 1) << 1;
        int bytes = capacity * ROW_BYTES + slots * MAP_SLOT_BYTES + ALIGNMENT_SLACK;
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateArena(bytes).mapErr(UiIngress::storageFailure)
                    .andThen(arena -> arena.allocateBatch(List.of(
                            new ArenaColumnRequest(ArenaColumnType.LONG, capacity),
                            new ArenaColumnRequest(ArenaColumnType.LONG, capacity),
                            new ArenaColumnRequest(ArenaColumnType.INT, capacity)))
                            .mapErr(UiIngress::storageFailure)
                            .andThen(columns -> PrimitiveLongIntHashMap.allocate(arena, slots)
                                    .mapErr(UiIngress::storageFailure)
                                    .map(heads -> new UiIngress(scope, capacity, columns, heads))));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    private static UiError storageFailure(Object ignored) {
        return UiError.INGRESS_MEMORY;
    }

    /** At most one request per player per tick and a bounded global total. No per-request node allocation. */
    public boolean admit(UUID player) {
        checkOpen();
        requireNonNull(player);
        if (size == capacity) {
            return false;
        }
        long high = player.getMostSignificantBits();
        long low = player.getLeastSignificantBits();
        long key = high ^ Long.rotateLeft(low, HASH_ROTATION);
        int head = heads.getOrDefault(key, EMPTY);
        for (int row = head; row != EMPTY; row = next.get(row)) {
            // Compare all 128 bits in one predicate, without an unreachable short-circuit branch.
            if (((highBits.get(row) ^ high) | (lowBits.get(row) ^ low)) == 0L) {
                return false;
            }
        }
        highBits.set(size, high);
        lowBits.set(size, low);
        next.set(size, head);
        // The map's 75% load limit exceeds the maximum number of admitted rows.
        // Existing keys are updated in place even when the map is full.
        heads.tryPut(key, size);
        size++;
        return true;
    }

    public void nextTick() {
        checkOpen();
        if (size != 0) {
            heads.clear();
            size = 0;
        }
    }

    @Override
    public void close() {
        checkOwner();
        scope.close();
        closed = true;
    }

    private void checkOpen() {
        checkOwner();
        if (closed) {
            throw new IllegalStateException("UI ingress is closed");
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("UI ingress belongs to another thread");
        }
    }
}
