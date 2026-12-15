package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One local idle step, not a task, path search or persistent home assignment. */
public final class CitizenIdleRoam {
    public static final int HOME_RADIUS = 12;
    private static final int MIN_START_DELAY = 1;
    public static final int MAX_START_DELAY = 36;
    static final int MIN_PAUSE = 46;
    static final int MAX_PAUSE = 118;
    private static final long PAUSE_SALT = 0xD6E8FEB86659FD93L;
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};

    private CitizenIdleRoam() {}

    /** Ordinary idle movement must never compete with held work or an intermediate stance.
     * No diagnostic or experimental setting participates in gameplay eligibility. */
    public static boolean eligible(int restOffset, boolean projectionReady, boolean busy) {
        return restOffset == 0 && projectionReady && !busy;
    }

    /** Remote passive life is allowed only with authenticated private-world policy.
     * This is not permission to change blocks, withdraw stock or admit work. */
    public static boolean permitsLife(boolean authenticatedOwner, boolean ownerLocal, boolean trustedPrivateWorld) {
        return authenticatedOwner && (ownerLocal || trustedPrivateWorld);
    }

    /** Positive phase offset inside the bounded projection turn, not a world query. */
    public static int startDelay(UUID citizen, long projectionTurn) {
        return MIN_START_DELAY + sample(citizen, projectionTurn, MAX_START_DELAY - MIN_START_DELAY + 1);
    }

    /** Individual rest after a local roam attempt. Uses a different stream from start phase. */
    public static int pause(UUID citizen, long attemptTick) {
        return MIN_PAUSE + sample(citizen, attemptTick ^ PAUSE_SALT, MAX_PAUSE - MIN_PAUSE + 1);
    }

    /** Age changes the frequency of free daytime movement, never route speed or work. */
    public static int pause(UUID citizen, long attemptTick, CitizenLifeProfile.Stage stage) {
        return pause(citizen, attemptTick, stage, CitizenHomeRest.night(attemptTick));
    }

    /** Native day/night is independent of the monotonic scheduling tick. */
    public static int pause(UUID citizen, long attemptTick, CitizenLifeProfile.Stage stage, boolean night) {
        requireNonNull(stage);
        int ordinary = pause(citizen, attemptTick);
        if (night) return ordinary;
        return switch (stage) {
            case INFANT -> ordinary * 2;
            case CHILD -> ordinary * 2 / 3;
            case ADOLESCENT -> ordinary * 5 / 6;
            case ADULT -> ordinary;
            case ELDER -> ordinary * 3 / 2;
        };
    }

    /** Prefer another child for play without rejecting ordinary greetings. */
    public static boolean playPeers(CitizenLifeProfile.Stage first, CitizenLifeProfile.Stage second) {
        return first == CitizenLifeProfile.Stage.CHILD && second == CitizenLifeProfile.Stage.CHILD;
    }

    public static final int SOCIAL_RADIUS = 3;
    public static final int SOCIAL_CANDIDATES = 6;
    public static final int SOCIAL_PAUSE = 32;

    /** Occasional daytime greetings, independent of movement direction and pause. */
    public static boolean socialTurn(UUID citizen, long attemptTick) {
        return socialTurn(citizen, attemptTick, CitizenHomeRest.night(attemptTick));
    }

    public static boolean socialTurn(UUID citizen, long attemptTick, boolean night) {
        requireNonNull(citizen);
        return attemptTick >= 0 && !night
                && sample(citizen, attemptTick ^ 0xA0761D6478BD642FL, 4) == 0;
    }

    /** Nearby greetings do not require a movement route. */
    public static boolean socialDistance(double squared) {
        return Double.isFinite(squared) && squared >= 1 && squared <= SOCIAL_RADIUS * SOCIAL_RADIUS;
    }

    private static int sample(UUID citizen, long turn, int span) {
        long mixed = citizen.getMostSignificantBits() ^ Long.rotateLeft(citizen.getLeastSignificantBits(), 29)
                ^ turn * 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ mixed >>> 30) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
        return (int) Long.remainderUnsigned(mixed ^ mixed >>> 31, span);
    }

    public static Option<BlockPoint> choose(UUID citizen, long turn, BlockPoint home, BlockPoint feet,
            Cuboid territory, Predicate<BlockPoint> walkable) {
        requireNonNull(citizen);
        requireNonNull(home);
        requireNonNull(feet);
        requireNonNull(territory);
        requireNonNull(walkable);
        if (!territory.contains(feet) || !near(home, feet.x(), feet.z())) return none();

        // Independently vary the initial direction and the fallback rotation.
        // Obstacles should not make every resident turn the same way.
        int order = sample(citizen, turn ^ 0xE7037ED1A0B428DBL, 8);
        int start = order & 3;
        int stride = (order & 4) == 0 ? 1 : -1;
        for (int attempt = 0; attempt < DX.length; attempt++) {
            int direction = (start + attempt * stride) & 3;
            long x = (long) feet.x() + DX[direction];
            long z = (long) feet.z() + DZ[direction];
            if (x < territory.min().x() || x > territory.max().x()
                    || z < territory.min().z() || z > territory.max().z() || !near(home, x, z)) continue;
            var target = new BlockPoint((int) x, feet.y(), (int) z);
            if (walkable.test(target)) return some(target);
        }
        return none();
    }

    private static boolean near(BlockPoint home, long x, long z) {
        return Math.abs(x - home.x()) + Math.abs(z - home.z()) <= HOME_RADIUS;
    }
}
