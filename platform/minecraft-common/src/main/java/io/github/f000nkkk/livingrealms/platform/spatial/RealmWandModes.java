package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static java.util.Objects.requireNonNull;

/** Bounded, transient, server-owner-confined per-player wand mode overrides. */
public final class RealmWandModes {

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, RealmWandMode> overrides = new HashMap<>();

    public RealmWandModes(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid wand mode capacity");
        }
        this.capacity = capacity;
    }

    public RealmWandMode get(UUID player) {
        checkOwner();
        return overrides.getOrDefault(requireNonNull(player), RealmWandMode.CREATE);
    }

    /** Default mode consumes no storage, and existing overrides can change at capacity. */
    public boolean set(UUID player, RealmWandMode mode) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(mode);
        if (mode == RealmWandMode.CREATE) {
            overrides.remove(player);
            return true;
        }
        if (!overrides.containsKey(player) && overrides.size() >= capacity) {
            return false;
        }
        overrides.put(player, mode);
        return true;
    }

    public void retain(Predicate<UUID> connected) {
        checkOwner();
        overrides.keySet().removeIf(requireNonNull(connected).negate());
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Wand modes belong to another thread");
        }
    }
}
