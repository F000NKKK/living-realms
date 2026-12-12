package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** Detached candidate geometry only: the host must verify terrain, occupancy and routes. */
public final class CitizenStudyTravel {
    public static final int MAX_RENDEZVOUS_ANCHORS = 16;

    private CitizenStudyTravel() {}

    /** At most four whole-block, same-level destinations beside a teacher
     * already in the designated area and inside the moving participant's local route window. */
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

    /** A bounded shortlist of first arrivals for two participants outside the area.
     * Each anchor is within the mentor's local window and has at least one distinct
     * adjacent geometrically reachable pupil goal. No terrain access or path guarantee.
     * The nearest combined Manhattan distance wins; coordinates break ties.
     */
    public static List<BlockPoint> rendezvousAnchors(Cuboid area, BlockPoint mentor, BlockPoint pupil) {
        requireNonNull(area);
        requireNonNull(mentor);
        requireNonNull(pupil);
        if (area.contains(mentor) || area.contains(pupil) || mentor.equals(pupil)) return List.of();
        int horizontal = CitizenPathSearch.HORIZONTAL_RADIUS;
        int vertical = CitizenPathSearch.VERTICAL_RADIUS;
        var candidates = new ArrayList<BlockPoint>();
        for (long x = Math.max(area.min().x(), (long) mentor.x() - horizontal);
                x <= Math.min(area.max().x(), (long) mentor.x() + horizontal); x++) {
            for (long y = Math.max(area.min().y(), (long) mentor.y() - vertical);
                    y <= Math.min(area.max().y(), (long) mentor.y() + vertical); y++) {
                for (long z = Math.max(area.min().z(), (long) mentor.z() - horizontal);
                        z <= Math.min(area.max().z(), (long) mentor.z() + horizontal); z++) {
                    var anchor = new BlockPoint((int) x, (int) y, (int) z);
                    if (!goals(area, pupil, anchor).isEmpty()) candidates.add(anchor);
                }
            }
        }
        candidates.sort(Comparator.comparingLong((BlockPoint point) -> distance(mentor, point) + distance(pupil, point))
                .thenComparingInt(BlockPoint::x).thenComparingInt(BlockPoint::y).thenComparingInt(BlockPoint::z));
        return List.copyOf(candidates.subList(0, Math.min(MAX_RENDEZVOUS_ANCHORS, candidates.size())));
    }

    /** Match the motion reservation's conservative two-block body clearance. */
    public static boolean seatsOverlap(BlockPoint a, BlockPoint b) {
        requireNonNull(a);
        requireNonNull(b);
        return a.x() == b.x() && a.z() == b.z() && Math.abs((long) a.y() - b.y()) < 2;
    }

    /** The rest coordinates that conflict with this seat, without integer wrapping. */
    public static List<BlockPoint> blockedSeatCells(BlockPoint seat) {
        requireNonNull(seat);
        var cells = new ArrayList<BlockPoint>(3);
        if (seat.y() > Integer.MIN_VALUE) cells.add(new BlockPoint(seat.x(), seat.y() - 1, seat.z()));
        cells.add(seat);
        if (seat.y() < Integer.MAX_VALUE) cells.add(new BlockPoint(seat.x(), seat.y() + 1, seat.z()));
        return List.copyOf(cells);
    }

    private static long distance(BlockPoint a, BlockPoint b) {
        return Math.abs((long) a.x() - b.x()) + Math.abs((long) a.y() - b.y()) + Math.abs((long) a.z() - b.z());
    }
}
