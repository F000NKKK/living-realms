package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Fixed-capacity owner-thread reservation table for transient horizontal motions.
 * Both cells of the corridor are reserved until the host commits or aborts the
 * step. The two-block-tall projection also conflicts with a corridor one level
 * above or below. This table is not a terrain or native collision authority.
 * Never share this mutable table with workers; the server owner manages leases.
 */
public final class CitizenMotionReservations {

    public static final int CAPACITY = 8;

    public enum Failure { DUPLICATE_CITIZEN, CORRIDOR_OCCUPIED, CAPACITY }

    /** Release uses the exact issued lease instance, not value equality. */
    public record Lease(UUID citizen, NamespacedId dimension, CitizenStepMotion motion) {}

    private final Lease[] slots = new Lease[CAPACITY];

    public Result<Lease, Failure> acquire(UUID citizen, NamespacedId dimension, CitizenStepMotion motion) {
        requireNonNull(citizen);
        requireNonNull(dimension);
        requireNonNull(motion);
        int free = -1;
        for (int index = 0; index < slots.length; index++) {
            var existing = slots[index];
            if (existing == null) {
                if (free < 0) {
                    free = index;
                }
                continue;
            }
            if (existing.citizen().equals(citizen)) {
                return err(Failure.DUPLICATE_CITIZEN);
            }
            if (existing.dimension().equals(dimension) && overlaps(existing.motion(), motion)) {
                return err(Failure.CORRIDOR_OCCUPIED);
            }
        }
        if (free < 0) {
            return err(Failure.CAPACITY);
        }
        var lease = new Lease(citizen, dimension, motion);
        slots[free] = lease;
        return ok(lease);
    }

    /** A rest candidate must not land in another in-flight corridor. */
    public boolean covers(NamespacedId dimension, BlockPoint point) {
        requireNonNull(dimension);
        requireNonNull(point);
        for (var lease : slots) {
            if (lease != null && lease.dimension().equals(dimension)
                    && (overlaps(lease.motion().start(), point) || overlaps(lease.motion().end(), point))) return true;
        }
        return false;
    }

    /** Stale, forged and already released leases cannot release a newer reservation. */
    public boolean release(Lease lease) {
        requireNonNull(lease);
        for (int index = 0; index < slots.length; index++) {
            if (slots[index] == lease) {
                slots[index] = null;
                return true;
            }
        }
        return false;
    }

    private static boolean overlaps(CitizenStepMotion a, CitizenStepMotion b) {
        return overlaps(a.start(), b.start()) || overlaps(a.start(), b.end())
                || overlaps(a.end(), b.start()) || overlaps(a.end(), b.end());
    }

    private static boolean overlaps(BlockPoint a, BlockPoint b) {
        return a.x() == b.x() && a.z() == b.z() && Math.abs((long) a.y() - b.y()) < 2;
    }
}
