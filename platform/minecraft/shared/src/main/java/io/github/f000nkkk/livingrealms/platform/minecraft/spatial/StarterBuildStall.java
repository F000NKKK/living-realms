package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.NativeOutcome;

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

    private int attempts;

    boolean exhausted() {
        if (attempts < MAX_ATTEMPTS) attempts++;
        return attempts == MAX_ATTEMPTS;
    }

    void progressed() {
        attempts = 0;
    }
}
