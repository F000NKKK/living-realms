package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded, transient edit targets; revisions are captured, never silently advanced. */
public final class RealmZoneTargets {

    public record Target(UUID id, NamespacedId dimension, Revision revision) {}

    private static final Comparator<SpatialZone> ORDER = Comparator
            .comparingLong((SpatialZone zone) -> zone.definition().bounds().volume())
            .thenComparing(SpatialZone::id);

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, Target> targets = new HashMap<>();

    public RealmZoneTargets(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid target capacity");
        }
        this.capacity = capacity;
    }

    /** Query an authenticated scope; prefer the smallest visible zone, then UUID. */
    public static Option<SpatialZone> pick(PlayerZoneAccess access, BlockPoint point,
            Predicate<SpatialZone> visible) {
        var candidate = access.intersecting(new Cuboid(point, point)).stream()
                .filter(visible).min(ORDER);
        return candidate.isPresent() ? some(candidate.get()) : none();
    }

    public boolean set(UUID player, SpatialZone zone) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(zone);
        if (!zone.owner().equals(player)) {
            return false;
        }
        if (!targets.containsKey(player) && targets.size() >= capacity) {
            return false;
        }
        targets.put(player, new Target(zone.id(), zone.definition().dimension(), zone.revision()));
        return true;
    }

    public Option<Target> get(UUID player, NamespacedId dimension) {
        checkOwner();
        requireNonNull(dimension);
        var target = targets.get(requireNonNull(player));
        if (target == null) {
            return none();
        }
        if (!target.dimension().equals(dimension)) {
            targets.remove(player);
            return none();
        }
        return some(target);
    }

    public void retain(Predicate<UUID> connected) {
        checkOwner();
        targets.keySet().removeIf(requireNonNull(connected).negate());
    }

    public void clear(UUID player) {
        checkOwner();
        targets.remove(requireNonNull(player));
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Zone targets belong to another thread");
        }
    }
}
