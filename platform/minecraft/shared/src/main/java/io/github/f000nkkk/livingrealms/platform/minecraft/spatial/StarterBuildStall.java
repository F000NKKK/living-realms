package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.NativeOutcome;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

/** Construction retries retain the accepted order; only feedback is de-duplicated. */
final class StarterBuildStall {
    enum Obstruction {
        RETREAT("shelter_home_no_retreat"),
        WORLD_CHANGED("shelter_home_waiting_for_site");

        private final String message;
        Obstruction(String message) { this.message = message; }
        String message() { return message; }
    }

    enum TravelArrival { REACHED, WAIT_FOR_PROJECTION, UNREACHED }

    /** Extend a monotonic lease only for admitted progress; saturate instead of wrapping at Long.MAX_VALUE. */
    static long extendLease(long current, long now, long duration, boolean eligible) {
        if (duration <= 0) throw new IllegalArgumentException("Nonpositive lease duration");
        if (!eligible) return current;
        long deadline = now > Long.MAX_VALUE - duration ? Long.MAX_VALUE : now + duration;
        return Math.max(current, deadline);
    }

    /** Logical arrival alone cannot authorize work. A temporarily missing or stale projection
     * is not a rejected route; reconciliation may restore the very same stance. */
    static TravelArrival arrival(BlockPoint goal, Option<BlockPoint> logicalRest, Predicate<BlockPoint> liveAt) {
        if (logicalRest.isNone()) {
            return TravelArrival.WAIT_FOR_PROJECTION;
        }
        if (!logicalRest.isSomeAnd(goal::equals)) {
            return TravelArrival.UNREACHED;
        }
        return liveAt.test(goal) ? TravelArrival.REACHED : TravelArrival.WAIT_FOR_PROJECTION;
    }

    /** One journal publication may be reused only after a proven pre-write refusal. */
    static final class WriteGate {
        private enum Phase { IDLE, SAVING, READY, APPLYING, STOPPED }
        private Phase phase = Phase.IDLE;

        boolean ready() { return phase == Phase.READY; }

        void saving() { move(Phase.IDLE, Phase.SAVING); }

        /** Replace an unapplied live debit capability with a read-only observation. */
        void superseding() { move(Phase.READY, Phase.SAVING); }

        void confirmed() { move(Phase.SAVING, Phase.READY); }

        /**
         * A changed stance is only a detached navigation hint. The same
         * journal remains held, and the native write must revalidate it.
         */
        List<BlockPoint> alternateWitness(BlockPoint current, Predicate<BlockPoint> usable,
                java.util.function.Function<BlockPoint, List<BlockPoint>> retreat) {
            if (!ready() || !usable.test(current)) return List.of();
            var witness = List.copyOf(retreat.apply(current));
            return witness.isEmpty() || !current.equals(witness.getFirst()) ? List.of() : witness;
        }

        void enter() { move(Phase.READY, Phase.APPLYING); }

        void outcome(NativeOutcome outcome) {
            move(Phase.APPLYING, switch (outcome) {
                case NO_EFFECT -> Phase.READY;
                case APPLIED -> Phase.IDLE;
                case UNCERTAIN -> Phase.STOPPED;
            });
        }

        private void move(Phase expected, Phase next) {
            if (phase != expected) throw new IllegalStateException("Shelter write admission is " + phase);
            phase = next;
        }
    }

    /** A checked escape corridor is a hint, not a reservation of future terrain. */
    static final class ReturnRoute {
        private List<BlockPoint> witness = List.of();
        private int rejectedThrough = -1;

        void planned(List<BlockPoint> points) {
            witness = List.copyOf(points);
            rejectedThrough = -1;
        }

        BlockPoint destination(BlockPoint start, BlockPoint refuge) {
            if (start.equals(refuge)) return refuge;
            int index = witness.indexOf(start);
            if (index < 0 && rejectedThrough < 0) return refuge;
            int next = Math.max(index, rejectedThrough) + 1;
            return next < witness.size() ? witness.get(next) : refuge;
        }

        void rejected(BlockPoint tried, BlockPoint refuge) {
            // Skip an invalid intermediate point, leaving later waypoints
            // available when refuge itself exceeds the local search window.
            if (!tried.equals(refuge)) rejectedThrough = Math.max(rejectedThrough, witness.indexOf(tried));
        }
    }

    /** One candidate per navigation attempt; revisit after terrain changes instead of cancelling the build. */
    static final class RepairApproach {
        private static final int[] HEIGHTS = {1, 0, 2, -1};
        private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1},
                {-2, 0}, {2, 0}, {0, -2}, {0, 2}, {-1, -1}, {-1, 1}, {1, -1}, {1, 1}};
        private static final int COUNT = 1 + HEIGHTS.length * SIDES.length;
        private BlockPoint target;
        private int cursor;

        BlockPoint next(BlockPoint broken, BlockPoint authored, BlockPoint start, Predicate<BlockPoint> usable) {
            if (!broken.equals(target)) {
                target = broken;
                cursor = 0;
            }
            for (int attempt = 0; attempt < COUNT; attempt++) {
                int index = cursor;
                cursor = (cursor + 1) % COUNT;
                var point = index == 0 ? authored : offset(broken, index - 1);
                if (point != null && !point.equals(start) && (index == 0 || !point.equals(authored))
                        && reach(point, broken) && usable.test(point)) return point;
            }
            return null;
        }

        void repaired() {
            target = null;
            cursor = 0;
        }

        static boolean reach(BlockPoint from, BlockPoint target) {
            long distance = Math.abs((long) from.x() - target.x()) + Math.abs((long) from.y() - target.y())
                    + Math.abs((long) from.z() - target.z());
            return distance > 0 && distance <= ShelterConstructionOrder.MAX_REACH;
        }

        private static BlockPoint offset(BlockPoint broken, int index) {
            var side = SIDES[index % SIDES.length];
            long x = (long) broken.x() + side[0], y = (long) broken.y() + HEIGHTS[index / SIDES.length];
            long z = (long) broken.z() + side[1];
            if (x != (int) x || y != (int) y || z != (int) z) return null;
            return new BlockPoint((int) x, (int) y, (int) z);
        }
    }

    /** Select a fresh stance for the same uncommitted cell, including the current position when it works. */
    static final class PlacementApproach {
        private static final int MAX_REJECTED = 64;
        private final RepairApproach alternatives = new RepairApproach();
        private final java.util.Set<BlockPoint> rejected = new java.util.HashSet<>();
        private boolean adapting;
        private BlockPoint selected;

        BlockPoint stance(BlockPoint authored) {
            return adapting ? selected : authored;
        }

        boolean canPreferCurrent(BlockPoint authored, BlockPoint current) {
            return !adapting && !current.equals(authored);
        }

        /** Avoid a walk when the observed position can work; live retreat is still checked separately. */
        BlockPoint preferCurrent(BlockPoint authored, BlockPoint current, Predicate<BlockPoint> usable) {
            if (canPreferCurrent(authored, current) && usable.test(current)) {
                adapting = true;
                selected = current;
            }
            return stance(authored);
        }

        BlockPoint choose(BlockPoint target, BlockPoint authored, BlockPoint start, Predicate<BlockPoint> usable) {
            Predicate<BlockPoint> fresh = point -> !rejected.contains(point) && usable.test(point);
            selected = fresh.test(start) ? start : alternatives.next(target, authored, start, fresh);
            if (selected == null) {
                // In a live world an obstructed route can reopen. Never treat
                // exhausting one finite pass as cancelling the order.
                rejected.clear();
                alternatives.repaired();
            }
            return selected;
        }

        void reject(BlockPoint stance) {
            adapting = true;
            if (rejected.size() >= MAX_REJECTED) rejected.clear();
            rejected.add(stance);
            selected = null;
        }

        void placed() {
            adapting = false;
            selected = null;
            rejected.clear();
            alternatives.repaired();
        }
    }

    private final java.util.EnumSet<Obstruction> reported = java.util.EnumSet.noneOf(Obstruction.class);

    boolean firstNotice(Obstruction reason) {
        return reported.add(reason);
    }
}
