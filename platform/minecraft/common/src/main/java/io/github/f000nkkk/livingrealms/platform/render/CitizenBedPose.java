package io.github.f000nkkk.livingrealms.platform.render;

import java.util.Optional;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

/** Detached render-only bed geometry. A cue never encodes an absolute position. */
public record CitizenBedPose(int headX, int headZ, int directionX, int directionZ) {
    private static final int ACTIVE = 1 << 8;
    private static final double BED_TOP = 9.0 / 16.0;

    public static int encode(BlockPoint head, BlockPoint foot, BlockPoint stance) {
        long hx = (long) head.x() - stance.x(), hz = (long) head.z() - stance.z();
        long dx = (long) head.x() - foot.x(), dz = (long) head.z() - foot.z();
        if (head.y() != foot.y() || head.y() != stance.y()
                || Math.abs(dx) + Math.abs(dz) != 1
                || Math.abs(hx) > 2 || Math.abs(hz) > 2) return 0;
        if (!valid((int) hx, (int) hz, (int) dx, (int) dz)) return 0;
        int direction = dx == 1 ? 0 : dx == -1 ? 1 : dz == 1 ? 2 : 3;
        return ACTIVE | (int) (hx + 2) | ((int) (hz + 2) << 3) | (direction << 6);
    }

    public static Optional<CitizenBedPose> decode(int cue) {
        if ((cue & ACTIVE) == 0 || (cue & ~511) != 0) return Optional.empty();
        int hx = (cue & 7) - 2, hz = ((cue >>> 3) & 7) - 2;
        int direction = (cue >>> 6) & 3;
        int dx = direction == 0 ? 1 : direction == 1 ? -1 : 0;
        int dz = direction == 2 ? 1 : direction == 3 ? -1 : 0;
        if (!valid(hx, hz, dx, dz)) return Optional.empty();
        return Optional.of(new CitizenBedPose(hx, hz, dx, dz));
    }

    private static boolean valid(int hx, int hz, int dx, int dz) {
        int fx = hx - dx, fz = hz - dz;
        int headDistance = Math.abs(hx) + Math.abs(hz), footDistance = Math.abs(fx) + Math.abs(fz);
        return Math.abs(hx) <= 2 && Math.abs(hz) <= 2 && headDistance > 0 && footDistance > 0
                && (headDistance == 1 || footDistance == 1);
    }

    /** A render cue is valid only at the original stable bedside cell center. */
    public static boolean atStance(BlockPoint stance, double x, double y, double z) {
        return Math.abs(x - (stance.x() + .5)) <= .0625
                && Math.abs(y - stance.y()) <= .0625
                && Math.abs(z - (stance.z() + .5)) <= .0625;
    }

    public double centerX() { return headX - directionX * .5; }
    public double centerZ() { return headZ - directionZ * .5; }
    public double surfaceY() { return BED_TOP; }
    public float yaw() { return directionX == 1 ? 90F : directionX == -1 ? -90F : directionZ == 1 ? 0F : 180F; }
}
