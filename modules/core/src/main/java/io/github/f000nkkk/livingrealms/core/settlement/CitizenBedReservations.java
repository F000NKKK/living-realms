package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Small owner-confined transient reservations; no saved position or block mutation. */
public final class CitizenBedReservations {
    public record Bed(NamespacedId dimension, BlockPoint head, BlockPoint foot) {
        public Bed {
            requireNonNull(dimension);
            requireNonNull(head);
            requireNonNull(foot);
            if (!neighbor(head, foot)) throw new IllegalArgumentException("Invalid bed pair");
        }

        public boolean adjacent(BlockPoint point) {
            return !head.equals(point) && !foot.equals(point) && (neighbor(head, point) || neighbor(foot, point));
        }

        private static boolean neighbor(BlockPoint a, BlockPoint b) {
            return a.y() == b.y() && Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z()) == 1;
        }

        boolean overlaps(Bed other) {
            return dimension.equals(other.dimension) && (head.equals(other.head) || head.equals(other.foot)
                    || foot.equals(other.head) || foot.equals(other.foot));
        }
    }

    public record Lease(UUID resident, Bed bed, BlockPoint stance) {}

    private final int capacity;
    private final LinkedHashMap<UUID, Lease> leases = new LinkedHashMap<>();

    public CitizenBedReservations(int capacity) {
        if (capacity < 1 || capacity > 64) throw new IllegalArgumentException("Invalid bed lease capacity");
        this.capacity = capacity;
    }

    public Optional<Lease> get(UUID resident) { return Optional.ofNullable(leases.get(resident)); }

    public boolean available(UUID resident, Bed bed) {
        requireNonNull(resident);
        requireNonNull(bed);
        var current = leases.get(resident);
        if (current != null) return current.bed().equals(bed);
        return leases.size() < capacity
                && leases.values().stream().noneMatch(lease -> lease.bed().overlaps(bed));
    }

    public boolean stanceAvailable(UUID resident, NamespacedId dimension, BlockPoint point) {
        return leases.values().stream().noneMatch(lease -> !lease.resident().equals(resident)
                && lease.bed().dimension().equals(dimension) && lease.stance().equals(point));
    }

    public boolean reserve(UUID resident, Bed bed, BlockPoint stance) {
        if (bed == null || stance == null || !bed.adjacent(stance) || !available(resident, bed)
                || !stanceAvailable(resident, bed.dimension(), stance)) return false;
        var current = leases.get(resident);
        if (current != null) return current.stance().equals(stance);
        leases.put(resident, new Lease(resident, bed, stance));
        return true;
    }

    public Optional<Lease> next() {
        var entry = leases.pollFirstEntry();
        if (entry == null) return Optional.empty();
        leases.put(entry.getKey(), entry.getValue());
        return Optional.of(entry.getValue());
    }

    public void release(UUID resident) { leases.remove(resident); }
    public void clear() { leases.clear(); }
}
