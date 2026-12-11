package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Owner-confined, bounded selection from a frozen server catalog. */
public final class RealmZoneTypes {

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Set<NamespacedId> catalog;
    private final NamespacedId defaultType;
    private final Map<UUID, NamespacedId> overrides = new HashMap<>();

    public RealmZoneTypes(int capacity, Set<NamespacedId> catalog, NamespacedId defaultType) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid zone type capacity");
        }
        this.capacity = capacity;
        this.catalog = Set.copyOf(catalog);
        this.defaultType = requireNonNull(defaultType);
        if (!this.catalog.contains(defaultType)) {
            throw new IllegalArgumentException("Default type not in catalog");
        }
    }

    public NamespacedId get(UUID player) {
        checkOwner();
        return overrides.getOrDefault(requireNonNull(player), defaultType);
    }

    public boolean set(UUID player, NamespacedId type) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(type);
        if (!catalog.contains(type)) {
            return false;
        }
        if (defaultType.equals(type)) {
            overrides.remove(player);
            return true;
        }
        if (!overrides.containsKey(player) && overrides.size() >= capacity) {
            return false;
        }
        overrides.put(player, type);
        return true;
    }

    public void retain(Predicate<UUID> connected) {
        checkOwner();
        overrides.keySet().removeIf(requireNonNull(connected).negate());
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Zone types belong to another thread");
        }
    }
}
