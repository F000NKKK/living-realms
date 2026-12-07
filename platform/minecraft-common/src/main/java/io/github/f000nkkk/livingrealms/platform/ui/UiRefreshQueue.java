package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

import static java.util.Objects.requireNonNull;

/** Owner-thread, bounded coalescing queue for deferred authoritative UI state publication. */
public final class UiRefreshQueue<C> {

    private record Pending<C>(C context, long dueTick) {}

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final long delayTicks;
    private final Map<UUID, Pending<C>> pending = new LinkedHashMap<>();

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
            if (previous.context().equals(context)) {
                return true;
            }
        } else if (pending.size() >= capacity) {
            return false;
        }
        if (tick > Long.MAX_VALUE - delayTicks) {
            return false;
        }
        pending.put(player, new Pending<>(context, tick + delayTicks));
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
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var value = entry.getValue();
            if (tick >= value.dueTick()) {
                var player = entry.getKey();
                iterator.remove();
                publish.accept(player, value.context());
            }
        }
    }

    public void cancel(UUID player) {
        checkOwner();
        pending.remove(requireNonNull(player));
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
