package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal.StepPose;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;

/** Converts sagittal world targets into the wide humanoid model's Y-down, Z-back coordinates. */
record CitizenRehearsalModelPose(float down, float back, float leadHip, float leadKnee,
        float trailHip, float trailKnee) {

    private static final int BOOT_CONTACT_REFINEMENTS = 10;
    private static final double BOOT_GROW = CitizenBodyShape.BOOT_LAYER_GROW_PIXELS
            + CitizenBodyShape.OUTER_LIMB_GROW_PIXELS;
    private static final double BOOT_HALF_DEPTH = CitizenBodyShape.VANILLA_LIMB_WIDTH_PIXELS / 2.0 + BOOT_GROW;
    private static final float TURNAROUND_TICK = CitizenAscentRehearsal.VISUAL_REHEARSAL_TICKS / 2F;

    static CitizenRehearsalModelPose sample(double rise, float age, float entityScale, float legScale) {
        if (!(age >= 0 && age < 2 * TURNAROUND_TICK) || !(entityScale > 0) || !(legScale > 0)) return null;
        float halfAge = Math.min(age, 2 * TURNAROUND_TICK - age);
        double progress = halfAge / TURNAROUND_TICK;
        double pixelsPerBlock = 16.0 / entityScale;
        double legLength = CitizenBodyShape.VANILLA_SEGMENT_PIXELS * legScale / pixelsPerBlock;
        var solved = CitizenAscentRehearsal.visualPose(rise, progress, legLength).toOptional();
        if (solved.isEmpty()) return null;
        return project(solved.orElseThrow(), legLength, pixelsPerBlock, 0, 0, false);
    }

    /** A cardinal edge always flips cell parity. Salt by citizen to avoid lockstep.
     * The choice is fixed for the synchronized step, including interpolation or replay. */
    static boolean terrainLeadsLeft(double originX, double originZ, int identityHash) {
        return (((int) Math.floor(originX) ^ (int) Math.floor(originZ) ^ identityHash) & 1) == 0;
    }

    static CitizenRehearsalModelPose terrain(double rise, float age, float entityScale, float legScale,
            double renderedForward, double renderedUp) {
        if (!(entityScale > 0) || !(legScale > 0)
                || !(renderedForward >= -.125 && renderedForward <= 1.125)
                || !(Math.abs(renderedUp) <= .625)) return null;
        double progress = Math.clamp((double) age / CitizenStepMotion.TERRAIN_TICKS, 0, 1);
        double pixelsPerBlock = 16.0 / entityScale;
        double legLength = CitizenBodyShape.VANILLA_SEGMENT_PIXELS * legScale / pixelsPerBlock;
        var solved = CitizenAscentRehearsal.terrainVisualPose(rise, progress, legLength).toOptional();
        return solved.isEmpty() ? null : project(solved.orElseThrow(), legLength, pixelsPerBlock,
                renderedForward, renderedUp, true);
    }

    private static CitizenRehearsalModelPose project(StepPose pose, double legLength, double pixelsPerBlock,
            double renderedForward, double renderedUp, boolean supportBoots) {
        var lead = angles(pose.hip(), pose.leadKnee(), pose.feet().lead(), legLength, supportBoots);
        var trail = angles(pose.hip(), pose.trailKnee(), pose.feet().trail(), legLength, supportBoots);
        return new CitizenRehearsalModelPose(
                (float) ((legLength - pose.hip().y() + renderedUp) * pixelsPerBlock),
                (float) ((renderedForward - pose.hip().x()) * pixelsPerBlock),
                lead.hip(), lead.knee(), trail.hip(), trail.knee());
    }

    private record JointAngles(float hip, float knee) {}

    /** Keep the boot's lowest sole edge at the prescribed height, not its center.
     * The neutral shell overlap is retained so entry and exit still match vanilla.
     * This is render-only and does not authorize the server's swept collision. */
    private static JointAngles angles(Feet hip, Feet knee, Feet sole, double length, boolean supportBoots) {
        float originalHip = angle(hip, knee);
        float originalLower = angle(knee, sole);
        var original = new JointAngles(originalHip, originalLower - originalHip);
        double unit = length / CitizenBodyShape.VANILLA_SEGMENT_PIXELS;
        if (!supportBoots || shellDrop(originalLower, unit) <= 1e-6) return original;
        double forward = hip.x() - sole.x();
        double height = hip.y() - sole.y();
        double min = 0;
        double max = Math.min(BOOT_HALF_DEPTH * unit, height - 1e-6);
        if (max <= 0) return original;
        var upper = flex(forward, height - max, length);
        if (max < shellDrop(upper.hip() + upper.knee(), unit)) return original;
        for (int i = 0; i < BOOT_CONTACT_REFINEMENTS; i++) {
            double mid = (min + max) / 2;
            var at = flex(forward, height - mid, length);
            if (mid < shellDrop(at.hip() + at.knee(), unit)) {
                min = mid;
            } else {
                max = mid;
                upper = at;
            }
        }
        return upper;
    }

    private static JointAngles flex(double forward, double height, double length) {
        double base = Math.atan2(forward, height);
        double bend = Math.acos(Math.min(1, Math.hypot(forward, height) / length));
        return new JointAngles((float) (base - bend), (float) (2 * bend));
    }

    static double shellDrop(double lower, double unit) {
        return unit * (BOOT_GROW * (Math.cos(lower) - 1) + BOOT_HALF_DEPTH * Math.abs(Math.sin(lower)));
    }

    private static float angle(Feet top, Feet bottom) {
        return (float) Math.atan2(top.x() - bottom.x(), top.y() - bottom.y());
    }
}
