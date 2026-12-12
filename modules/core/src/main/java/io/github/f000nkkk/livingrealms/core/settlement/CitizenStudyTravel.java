package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** Detached candidate geometry only: the host must verify terrain, occupancy and routes. */
public final class CitizenStudyTravel {
    private CitizenStudyTravel() {}

    /** At most four whole-block, same-level destinations beside a teacher
     * already in the designated area and inside the pupil's local route window. */
    public static List<BlockPoint> goals(Cuboid area, BlockPoint pupil, BlockPoint teacher) {
        requireNonNull(area);
        requireNonNull(pupil);
        requireNonNull(teacher);
        if (!area.contains(teacher) || area.contains(pupil)
                || Math.abs((long) pupil.y() - teacher.y()) > CitizenPathSearch.VERTICAL_RADIUS) return List.of();
        var goals = new ArrayList<BlockPoint>(4);
        for (int[] delta : new int[][]{{-1, 0}, {0, -1}, {0, 1}, {1, 0}}) {
            long x = (long) teacher.x() + delta[0], z = (long) teacher.z() + delta[1];
            if (x < Integer.MIN_VALUE || x > Integer.MAX_VALUE || z < Integer.MIN_VALUE || z > Integer.MAX_VALUE
                    || Math.abs(x - pupil.x()) > CitizenPathSearch.HORIZONTAL_RADIUS
                    || Math.abs(z - pupil.z()) > CitizenPathSearch.HORIZONTAL_RADIUS) continue;
            var point = new BlockPoint((int) x, teacher.y(), (int) z);
            if (area.contains(point)) goals.add(point);
        }
        return List.copyOf(goals);
    }
}
