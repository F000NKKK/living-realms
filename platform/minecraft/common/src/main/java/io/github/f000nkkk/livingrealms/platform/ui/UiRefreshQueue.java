package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

import static java.util.Objects.requireNonNull;

/** Owner-thread, bounded coalescing queue for deferred authoritative UI state publication. */
public final class UiRefreshQueue<C> {

    /** Recycled only on the owner thread; a free entry retains no player context. */
    private static final class Pending<C> {
        private C context;
        private long dueTick;

        private void assign(C context, long dueTick) {
            this.context = context;
            this.dueTick = dueTick;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final long delayTicks;
    // Conservative lower bound: cancel/replacement can leave an earlier bound, never a later one.
    private long nextDueTick = Long.MAX_VALUE;
    private final Map<UUID, Pending<C>> pending = new LinkedHashMap<>();
    private final UiEntryPool<Pending<C>> pool = new UiEntryPool<>(Pending::new);

    public UiRefreshQueue(int capacity, long delayTicks) {
        if (capacity <= 0 || delayTicks <= 0) {
            throw new IllegalArgumentException("Invalid UI refresh limits");
        }
        this.capacity = capacity;
        this.delayTicks = delayTicks;
    }

    /**
     * Coalesce requests for the same player and context without postponing delivery.
     * A changed context replaces the pending publication.
     */
    public boolean schedule(UUID player, C context, long tick) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(context);
        checkTick(tick);
        var previous = pending.get(player);
        if (previous != null) {
            if (previous.context.equals(context)) {
                return true;
            }
        } else if (pending.size() >= capacity) {
            return false;
        }
        if (tick > Long.MAX_VALUE - delayTicks) {
            return false;
        }
        long dueTick = tick + delayTicks;
        nextDueTick = Math.min(nextDueTick, dueTick);
        if (previous != null) {
            previous.assign(context, dueTick);
        } else {
            var entry = pool.acquire();
            entry.assign(context, dueTick);
            pending.put(player, entry);
        }
        return true;
    }

    /**
     * Remove due entries before delivery. The consumer must revalidate connection and context
     * and must not reenter this queue. Failed publications are not retried automatically.
     */
    public void drain(long tick, BiConsumer<UUID, C> publish) {
        checkOwner();
        checkTick(tick);
        requireNonNull(publish);
        if (pending.isEmpty() || tick < nextDueTick) {
            return;
        }
        long earliestRemaining = Long.MAX_VALUE;
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var value = entry.getValue();
            if (tick >= value.dueTick) {
                var player = entry.getKey();
                var context = value.context;
                iterator.remove();
                recycle(value);
                publish.accept(player, context);
            } else {
                earliestRemaining = Math.min(earliestRemaining, value.dueTick);
            }
        }
        // If a consumer throws, the old conservative bound remains safe for the next drain.
        nextDueTick = earliestRemaining;
    }

    /** A matching scheduled publication already captures fresh state at its due tick. */
    public boolean hasPending(UUID player, C context) {
        checkOwner();
        requireNonNull(context);
        var entry = pending.get(requireNonNull(player));
        return entry != null && entry.context.equals(context);
    }

    public void cancel(UUID player) {
        checkOwner();
        var removed = pending.remove(requireNonNull(player));
        if (removed != null) {
            recycle(removed);
        }
    }

    /** Release obsolete contexts immediately, even when their deadlines have not arrived. */
    public void retain(BiPredicate<UUID, C> live) {
        checkOwner();
        requireNonNull(live);
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var value = entry.getValue();
            if (!live.test(entry.getKey(), value.context)) {
                iterator.remove();
                recycle(value);
            }
        }
    }

    private void recycle(Pending<C> entry) {
        // Internal free slot: clear the strong reference instead of allocating an Option wrapper.
        entry.context = null;
        entry.dueTick = 0L;
        pool.release(entry);
    }

    private static void checkTick(long tick) {
        if (tick < 0) {
            throw new IllegalArgumentException("Negative UI tick");
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("UI refresh queue belongs to another thread");
        }
    }
}
