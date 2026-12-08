package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded server-thread transient selections; no world reads or client authority. */
public final class RealmSelection {

    private record Corners(NamespacedId dimension, BlockPoint first, Option<BlockPoint> second) {}

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, Corners> selections = new HashMap<>();

    public RealmSelection(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid selection capacity");
        }
        this.capacity = capacity;
    }

    /** Set the first logical corner, preserving a second corner in the same dimension. */
    public boolean first(UUID player, NamespacedId dimension, BlockPoint point) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(dimension);
        requireNonNull(point);
        if (!selections.containsKey(player) && selections.size() >= capacity) {
            return false;
        }
        var previous = current(player, dimension);
        selections.put(player, new Corners(dimension, point, previous == null ? none() : previous.second()));
        return true;
    }

    /** Cross-dimension second corner clears the obsolete selection. */
    public boolean second(UUID player, NamespacedId dimension, BlockPoint point) {
        checkOwner();
        requireNonNull(point);
        var previous = current(player, dimension);
        if (previous == null) {
            return false;
        }
        selections.put(player, new Corners(dimension, previous.first(), some(point)));
        return true;
    }

    /** Initialize both corners from an existing immutable cuboid. */
    public boolean replace(UUID player, NamespacedId dimension, Cuboid bounds) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(dimension);
        requireNonNull(bounds);
        return replace(player, dimension, bounds.min(), bounds.max());
    }

    /** Preserve logical corner order when entering coordinates or crossing axes. */
    public boolean replace(UUID player, NamespacedId dimension, BlockPoint first, BlockPoint second) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(dimension);
        requireNonNull(first);
        requireNonNull(second);
        if (!selections.containsKey(player) && selections.size() >= capacity) {
            return false;
        }
        selections.put(player, new Corners(dimension, first, some(second)));
        return true;
    }

    /** Move the first logical corner while retaining the second, even when they cross. */
    public boolean moveFirst(UUID player, NamespacedId dimension, BlockPoint point) {
        checkOwner();
        requireNonNull(point);
        var previous = current(player, dimension);
        if (previous == null) {
            return false;
        }
        selections.put(player, new Corners(dimension, point, previous.second()));
        return true;
    }

    public Option<Cuboid> bounds(UUID player, NamespacedId dimension) {
        checkOwner();
        var previous = current(player, dimension);
        return previous == null ? none() : previous.second().map(point -> Cuboid.between(previous.first(), point));
    }

    /** Snapshot logical orientation without allocating a second copy of the bounds. */
    public CornerOrder order(UUID player, NamespacedId dimension) {
        checkOwner();
        var previous = current(player, dimension);
        return previous == null ? CornerOrder.NORMAL : previous.second()
                .map(point -> CornerOrder.between(previous.first(), point)).unwrapOr(CornerOrder.NORMAL);
    }

    /** Render the first block while waiting for the second corner. */
    public Option<Cuboid> preview(UUID player, NamespacedId dimension) {
        checkOwner();
        var previous = current(player, dimension);
        return previous == null ? none() : some(Cuboid.between(previous.first(),
                previous.second().unwrapOr(previous.first())));
    }

    /** Prune disconnected players on the server owner; no unbounded offline state. */
    public void retain(java.util.function.Predicate<UUID> connected) {
        checkOwner();
        selections.keySet().removeIf(requireNonNull(connected).negate());
    }

    public void clear(UUID player) {
        checkOwner();
        selections.remove(requireNonNull(player));
    }

    private Corners current(UUID player, NamespacedId dimension) {
        requireNonNull(dimension);
        var previous = selections.get(requireNonNull(player));
        if (previous != null && !previous.dimension().equals(dimension)) {
            selections.remove(player);
            return null;
        }
        return previous;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Selection belongs to another thread");
        }
    }
}
