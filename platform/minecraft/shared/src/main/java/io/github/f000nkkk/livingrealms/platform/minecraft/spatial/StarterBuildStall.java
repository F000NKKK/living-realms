package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

/** Consecutive unsuccessful attempts in the live builder loop; travel and journal I/O do not count. */
final class StarterBuildStall {
    static final int MAX_ATTEMPTS = 20;

    enum Obstruction {
        APPROACH("shelter_home_no_approach"),
        RETREAT("shelter_home_no_retreat"),
        MATERIAL("shelter_home_no_material");

        private final String message;
        Obstruction(String message) { this.message = message; }
        String message() { return message; }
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
