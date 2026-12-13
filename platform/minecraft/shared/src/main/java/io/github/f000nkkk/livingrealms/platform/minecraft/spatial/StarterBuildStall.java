package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.NativeOutcome;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

/** Consecutive unsuccessful attempts in the live builder loop; travel and journal I/O do not count. */
final class StarterBuildStall {
    static final int MAX_ATTEMPTS = 20;

    enum Obstruction {
        APPROACH("shelter_home_no_approach"),
        RETREAT("shelter_home_no_retreat"),
        MATERIAL("shelter_home_no_material"),
        STORAGE("shelter_home_storage_blocked"),
        WORLD_CHANGED("shelter_home_world_changed");

        private final String message;
        Obstruction(String message) { this.message = message; }
        String message() { return message; }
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

    private int attempts;

    boolean exhausted() {
        if (attempts < MAX_ATTEMPTS) attempts++;
        return attempts == MAX_ATTEMPTS;
    }

    void progressed() {
        attempts = 0;
    }
}
