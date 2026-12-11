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
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};

    private CitizenIdleRoam() {}

    public static Option<BlockPoint> choose(UUID citizen, long turn, BlockPoint home, BlockPoint feet,
            Cuboid territory, Predicate<BlockPoint> walkable) {
        requireNonNull(citizen);
        requireNonNull(home);
        requireNonNull(feet);
        requireNonNull(territory);
        requireNonNull(walkable);
        if (!territory.contains(feet) || !near(home, feet.x(), feet.z())) return none();

        // A fixed-turn parity can lock a four-citizen rotation in one direction.
        long salt = citizen.getMostSignificantBits() ^ citizen.getLeastSignificantBits()
                ^ (turn * 0x9E3779B97F4A7C15L);
        int start = (int) (salt >>> 62);
        for (int attempt = 0; attempt < DX.length; attempt++) {
            int direction = (start + attempt) & 3;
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
