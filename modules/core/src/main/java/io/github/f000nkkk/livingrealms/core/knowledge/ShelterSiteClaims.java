package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Cold owner-confined spatial exclusion for a bounded construction crew.
 * All competing ordinary and scaffold orders must use one domain. Protect
 * the complete planning grid, including intermediate routes, not merely the
 * explicit placement cells. Fixed reference metadata, not an ECS or native lock.
 * The host authenticates the selected plan, terrain and all external claims.
 */
public final class ShelterSiteClaims {
    public static final int CAPACITY = ShelterWorkReservations.CAPACITY;
    public enum Failure { INVALID_SITE, INVALID_SCHEDULE, DUPLICATE_ORDER, WORKER_BUSY, OVERLAP,
        CAPACITY, STALE_LEASE, UNVERIFIED_RELEASE }
    public enum Release { UNVERIFIED, CLEARED_AND_HANDED_OFF }

    /** Unforgeable within this domain; never a native mutation permit. */
    public static final class Lease {
        private final ShelterScaffoldOrder.Identity identity;
        private final Cuboid site;

        private Lease(ShelterScaffoldOrder.Identity identity, Cuboid site) {
            this.identity = identity;
            this.site = site;
        }

        public ShelterScaffoldOrder.Identity identity() { return identity; }
        public Cuboid site() { return site; }
    }

    private final Thread owner = Thread.currentThread();
    private final Lease[] active = new Lease[CAPACITY];

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Foreign construction claim owner");
    }

    /**
     * Reserve the exact bounded grid used by the planner. A caller must not
     * shrink that grid after planning. No terrain reads or callbacks during
     * admission. The host excludes external/completed structures and protects
     * routes outside the grid separately.
     */
    public Result<Lease, Failure> reserve(ShelterPlacementJournal.SavedPlan approved,
            Cuboid site, BlockPoint refuge, ShelterBuildSite.Schedule schedule) {
        checkOwner();
        requireNonNull(approved);
        requireNonNull(site);
        requireNonNull(refuge);
        requireNonNull(schedule);
        var bounds = approved.requirements().plan().bounds();
        if ((long) site.max().x() - site.min().x() + 1 > ShelterPlan.MAX_SIDE + 6
                || (long) site.max().z() - site.min().z() + 1 > ShelterPlan.MAX_SIDE + 6
                || (long) site.max().y() - site.min().y() + 1 > ShelterPlan.MAX_WALL_HEIGHT + 4
                || !site.contains(bounds.min()) || !site.contains(bounds.max())
                || !insideBody(site, refuge)) return err(Failure.INVALID_SITE);
        try {
            ShelterPlacementJournal.validateSchedule(approved,
                    new ShelterPlacementJournal.SavedSchedule(refuge, schedule.permanent()));
        } catch (IOException | IllegalArgumentException rejected) {
            return err(Failure.INVALID_SCHEDULE);
        }
        for (var entry : schedule.permanent()) {
            if (!insideBody(site, entry.stance())) return err(Failure.INVALID_SITE);
        }
        if (schedule.install().isEmpty()) {
            if (!schedule.remove().isEmpty()) return err(Failure.INVALID_SCHEDULE);
        } else if (ShelterScaffoldOrder.bind(approved, refuge, site, schedule).isErr()) {
            return err(Failure.INVALID_SCHEDULE);
        }

        int free = -1;
        for (int i = 0; i < active.length; i++) {
            var claim = active[i];
            if (claim == null) {
                if (free < 0) free = i;
                continue;
            }
            if (claim.identity.order().equals(approved.order())) return err(Failure.DUPLICATE_ORDER);
            if (claim.identity.worker().equals(approved.worker())) return err(Failure.WORKER_BUSY);
            if (claim.identity.dimension().equals(approved.dimension()) && claim.site.intersects(site)) {
                return err(Failure.OVERLAP);
            }
        }
        if (free < 0) return err(Failure.CAPACITY);
        var lease = new Lease(new ShelterScaffoldOrder.Identity(approved.order(), approved.settlement(),
                approved.worker(), approved.approval(), approved.dimension()), site);
        active[free] = lease;
        return ok(lease);
    }

    private static boolean insideBody(Cuboid site, BlockPoint feet) {
        return site.contains(feet) && feet.y() > site.min().y() && feet.y() < site.max().y();
    }

    /** Read-only exact lease check, including coordinates for a native action. */
    public boolean owns(Lease lease, NamespacedId dimension, BlockPoint point) {
        checkOwner();
        requireNonNull(lease);
        requireNonNull(dimension);
        requireNonNull(point);
        for (var claim : active) {
            if (claim == lease) return claim.identity.dimension().equals(dimension) && claim.site.contains(point);
        }
        return false;
    }

    /**
     * Do not release on cancellation, timeout or unknown effects. The host
     * must verify workers have left, scaffolds are absent, all pending writes
     * reconciled, and any permanent footprint protected by its durable owner.
     * This explicit acknowledgement does not perform those physical checks.
     */
    public Result<Boolean, Failure> release(Lease lease, Release evidence) {
        checkOwner();
        requireNonNull(lease);
        requireNonNull(evidence);
        for (int i = 0; i < active.length; i++) {
            if (active[i] != lease) continue;
            if (evidence != Release.CLEARED_AND_HANDED_OFF) return err(Failure.UNVERIFIED_RELEASE);
            active[i] = null;
            return ok(true);
        }
        return err(Failure.STALE_LEASE);
    }
}
