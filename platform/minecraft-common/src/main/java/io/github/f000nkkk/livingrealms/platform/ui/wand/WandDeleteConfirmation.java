package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTargets;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-thread, bounded, single-use deletion authorization for a live wand screen. */
public final class WandDeleteConfirmation<S> {

    private record Entry<S>(S scope, RealmZoneTargets.Target target, long issuedTick) {}

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final long lifetimeTicks;
    private final Map<UUID, Entry<S>> entries = new HashMap<>();

    public WandDeleteConfirmation(int capacity, long lifetimeTicks) {
        if (capacity <= 0 || lifetimeTicks <= 0) {
            throw new IllegalArgumentException("Invalid deletion confirmation limits");
        }
        this.capacity = capacity;
        this.lifetimeTicks = lifetimeTicks;
    }

    /** Caller must first verify the live view target and consume the request's UI ticket. */
    public boolean arm(UUID player, S scope, RealmZoneTargets.Target target, long tick) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(scope);
        requireNonNull(target);
        checkTick(tick);
        if (!entries.containsKey(player) && entries.size() >= capacity) {
            return false;
        }
        entries.put(player, new Entry<>(scope, target, tick));
        return true;
    }

    /** Discard an expired or changed target; a later refresh cannot resurrect it. */
    public boolean active(UUID player, S scope, Option<RealmZoneTargets.Target> current, long tick) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(scope);
        requireNonNull(current);
        checkTick(tick);
        var entry = entries.get(player);
        if (entry == null) {
            return false;
        }
        if (!entry.scope().equals(scope)) {
            return false;
        }
        if (tick < entry.issuedTick() || tick - entry.issuedTick() >= lifetimeTicks
                || !current.isSomeAnd(entry.target()::equals)) {
            entries.remove(player);
            return false;
        }
        return true;
    }

    /** Spend before the mutation, even when the subsequent world mutation fails. */
    public boolean consume(UUID player, S scope, RealmZoneTargets.Target target, long tick) {
        requireNonNull(target);
        if (!active(player, scope, some(target), tick)) {
            return false;
        }
        entries.remove(player);
        return true;
    }

    public void cancel(UUID player) {
        checkOwner();
        entries.remove(requireNonNull(player));
    }

    /** Called after subscription retention. Callback must not reenter this store. */
    public void retain(BiPredicate<UUID, S> live) {
        checkOwner();
        requireNonNull(live);
        entries.entrySet().removeIf(entry -> !live.test(entry.getKey(), entry.getValue().scope()));
    }

    private static void checkTick(long tick) {
        if (tick < 0) {
            throw new IllegalArgumentException("Negative UI tick");
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Deletion confirmations belong to another thread");
        }
    }
}
