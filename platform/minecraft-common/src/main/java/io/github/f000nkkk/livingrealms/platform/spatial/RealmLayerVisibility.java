package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Bounded, owner-thread-confined visibility overrides for a frozen semantic layer catalog. */
public final class RealmLayerVisibility {

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Set<NamespacedId> catalog;
    private final Map<UUID, Set<NamespacedId>> hidden = new HashMap<>();

    public RealmLayerVisibility(int capacity, Set<NamespacedId> catalog) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid layer visibility capacity");
        }
        this.capacity = capacity;
        this.catalog = Set.copyOf(catalog);
    }

    public Set<NamespacedId> catalog() {
        return catalog;
    }

    public boolean visible(UUID player, NamespacedId layer) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(layer);
        return catalog.contains(layer) && !hidden.getOrDefault(player, Set.of()).contains(layer);
    }

    /** Reject unknown layers and new overrides at capacity without changing existing preferences. */
    public boolean set(UUID player, NamespacedId layer, boolean visible) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(layer);
        if (!catalog.contains(layer)) {
            return false;
        }
        var layers = hidden.get(player);
        if (visible) {
            if (layers != null) {
                layers.remove(layer);
                if (layers.isEmpty()) {
                    hidden.remove(player);
                }
            }
            return true;
        }
        if (layers == null) {
            if (hidden.size() >= capacity) {
                return false;
            }
            layers = new HashSet<>();
            hidden.put(player, layers);
        }
        layers.add(layer);
        return true;
    }

    public void reset(UUID player) {
        checkOwner();
        hidden.remove(requireNonNull(player));
    }

    public void retain(Predicate<UUID> connected) {
        checkOwner();
        hidden.keySet().removeIf(requireNonNull(connected).negate());
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Layer visibility belongs to another thread");
        }
    }
}
