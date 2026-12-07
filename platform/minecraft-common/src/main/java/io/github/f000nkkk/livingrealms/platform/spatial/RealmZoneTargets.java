package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded, transient edit targets; revisions are captured, never silently advanced. */
public final class RealmZoneTargets {

    public record Target(UUID id, NamespacedId dimension, Revision revision) {}

    private record Entry(Target target, NamespacedId draftType) {}

    private static final Comparator<SpatialZone> ORDER = Comparator
            .comparingLong((SpatialZone zone) -> zone.definition().bounds().volume())
            .thenComparing(SpatialZone::id);

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, Entry> targets = new HashMap<>();

    public RealmZoneTargets(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid target capacity");
        }
        this.capacity = capacity;
    }

    /**
     * Query an authenticated scope; prefer the smallest visible zone, then UUID.
     * The visibility callback must not reenter the registry during traversal.
     */
    public static Option<SpatialZone> pick(PlayerZoneAccess access, BlockPoint point,
            Predicate<SpatialZone> visible) {
        var best = new BestTarget(requireNonNull(visible));
        access.visitIntersecting(new Cuboid(point, point), best);
        return fromNullable(best.zone);
    }

    /** Request-local reference accumulator; no candidate list or per-match wrapper. */
    private static final class BestTarget implements Consumer<SpatialZone> {
        private final Predicate<SpatialZone> visible;
        private SpatialZone zone;

        private BestTarget(Predicate<SpatialZone> visible) {
            this.visible = visible;
        }

        @Override
        public void accept(SpatialZone candidate) {
            if (visible.test(candidate) && (zone == null || ORDER.compare(candidate, zone) < 0)) {
                zone = candidate;
            }
        }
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
        targets.put(player, new Entry(new Target(zone.id(), zone.definition().dimension(), zone.revision()),
                zone.definition().type()));
        return true;
    }

    public Option<Target> get(UUID player, NamespacedId dimension) {
        return current(player, dimension).map(Entry::target);
    }

    public Option<NamespacedId> draftType(UUID player, NamespacedId dimension) {
        return current(player, dimension).map(Entry::draftType);
    }

    /** Change only transient type state, without advancing the captured revision. */
    public boolean setDraftType(UUID player, NamespacedId dimension, NamespacedId type,
            Set<NamespacedId> catalog) {
        checkOwner();
        requireNonNull(type);
        requireNonNull(catalog);
        if (!catalog.contains(type)) {
            return false;
        }
        return current(player, dimension).match(entry -> {
            targets.put(player, new Entry(entry.target(), type));
            return true;
        }, () -> false);
    }

    /** Commit both draft values through the authenticated scope using the captured revision. */
    public Result<SpatialZone, ZoneMutationError> confirm(UUID player, NamespacedId dimension,
            PlayerZoneAccess access, Cuboid bounds, Predicate<SpatialZone> visible) {
        checkOwner();
        requireNonNull(access);
        requireNonNull(bounds);
        requireNonNull(visible);
        return current(player, dimension).okOr(ZoneMutationError.NOT_FOUND)
                .andThen(entry -> access.inspect(entry.target().id()).filter(visible)
                        .okOr(ZoneMutationError.NOT_FOUND)
                        .andThen(zone -> access.edit(zone.id(), entry.target().revision(), entry.draftType(), bounds)))
                .inspect(zone -> targets.put(player, new Entry(
                        new Target(zone.id(), zone.definition().dimension(), zone.revision()), zone.definition().type())));
    }

    /** Apply a target action only to the exact identity and revision shown in the UI. */
    public Result<SpatialZone, ZoneMutationError> mutate(UUID player, NamespacedId dimension,
            PlayerZoneAccess access, Target expected, Predicate<SpatialZone> visible, boolean erase) {
        checkOwner();
        requireNonNull(access);
        requireNonNull(expected);
        requireNonNull(visible);
        return current(player, dimension).filter(entry -> entry.target().equals(expected))
                .okOr(ZoneMutationError.NOT_FOUND)
                .andThen(entry -> access.inspect(entry.target().id()).filter(visible)
                        .okOr(ZoneMutationError.NOT_FOUND)
                        .andThen(zone -> erase
                                ? access.remove(zone.id(), expected.revision())
                                : access.refresh(zone.id(), expected.revision())))
                .inspect(zone -> {
                    if (erase) {
                        targets.remove(player);
                    } else {
                        targets.put(player, new Entry(
                                new Target(zone.id(), zone.definition().dimension(), zone.revision()),
                                zone.definition().type()));
                    }
                });
    }

    private Option<Entry> current(UUID player, NamespacedId dimension) {
        checkOwner();
        requireNonNull(dimension);
        var target = targets.get(requireNonNull(player));
        if (target == null) {
            return none();
        }
        if (!target.target().dimension().equals(dimension)) {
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
