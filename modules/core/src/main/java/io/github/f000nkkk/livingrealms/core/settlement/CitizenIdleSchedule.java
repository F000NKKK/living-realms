package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.LinkedHashMap;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-confined offers for independent low-priority actions, not motion reservations. */
public final class CitizenIdleSchedule<T> {
    /** Cold reference payload, UUID index and reservation bookkeeping. */
    static final long RETAINED_BYTES = 512;
    private static final long GRACE_TICKS = 20;
    private record Entry<T>(long ready, T payload, MemoryReservation memory) {}

    private final MemoryBudget budget;
    private final int capacity;
    private final LinkedHashMap<UUID, Entry<T>> offers = new LinkedHashMap<>();
    private long nextReady = Long.MAX_VALUE;

    public CitizenIdleSchedule(MemoryBudget budget, int capacity) {
        this.budget = requireNonNull(budget);
        if (capacity <= 0) throw new IllegalArgumentException("Invalid idle capacity");
        this.capacity = capacity;
    }

    /** Do not replace an already queued offer for the same citizen. */
    public boolean offer(UUID citizen, long ready, T payload) {
        requireNonNull(citizen);
        requireNonNull(payload);
        if (ready < 0 || offers.size() >= capacity || offers.containsKey(citizen)) return false;
        var lease = budget.reserve(RETAINED_BYTES).ok().toOptional();
        if (lease.isEmpty()) return false;
        offers.put(citizen, new Entry<>(ready, payload, lease.orElseThrow()));
        nextReady = Math.min(nextReady, ready);
        return true;
    }

    /**
     * Expire stale optional work. Emit at most one due payload if the owner has
     * an apply slot, leaving other residents untouched and no world reads here.
     */
    public Option<T> poll(long now, boolean canApply) {
        if (offers.isEmpty() || now < nextReady) return none();
        T ready = null;
        long earliest = Long.MAX_VALUE;
        var iterator = offers.values().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            boolean due = now >= entry.ready();
            boolean expired = due && now - entry.ready() >= GRACE_TICKS;
            if (expired || (due && canApply && ready == null)) {
                iterator.remove();
                entry.memory().close();
                if (!expired) ready = entry.payload();
            } else {
                earliest = Math.min(earliest, entry.ready());
            }
        }
        nextReady = earliest;
        return ready == null ? none() : some(ready);
    }

    public void clear() {
        for (var entry : offers.values()) entry.memory().close();
        offers.clear();
        nextReady = Long.MAX_VALUE;
    }
}
