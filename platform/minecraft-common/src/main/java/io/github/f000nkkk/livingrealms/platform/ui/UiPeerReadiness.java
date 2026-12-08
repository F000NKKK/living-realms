package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

import static java.util.Objects.requireNonNull;

/** Bounded proof that a peer actually sent a packet on the feature's request channel. */
public final class UiPeerReadiness<S> {

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, S> peers = new HashMap<>();

    public UiPeerReadiness(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid UI peer capacity");
        }
        this.capacity = capacity;
    }

    /** The caller supplies the currently registered connection, not a cached packet sender. */
    public boolean mark(UUID player, S scope, S current) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(scope);
        if (!isCurrent(scope, current)) {
            return false;
        }
        var previous = peers.get(player);
        if (previous == scope) {
            return true;
        }
        if (previous == null && peers.size() >= capacity) {
            return false;
        }
        peers.put(player, scope);
        return true;
    }

    public boolean ready(UUID player, S scope) {
        checkOwner();
        requireNonNull(scope);
        return isCurrent(scope, peers.get(requireNonNull(player)));
    }

    /** Object identity is authoritative, even if a replacement has an equal value or UUID. */
    public static <T> boolean isCurrent(T candidate, T current) {
        return candidate != null && candidate == current;
    }

    public void retain(BiPredicate<UUID, S> live) {
        checkOwner();
        requireNonNull(live);
        peers.entrySet().removeIf(entry -> !live.test(entry.getKey(), entry.getValue()));
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("UI peer readiness belongs to another thread");
        }
    }
}
