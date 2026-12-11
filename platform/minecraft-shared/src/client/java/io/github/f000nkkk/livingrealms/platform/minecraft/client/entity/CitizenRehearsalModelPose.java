package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;

/** Converts sagittal world targets into the wide humanoid model's Y-down, Z-back coordinates. */
record CitizenRehearsalModelPose(float down, float back, float leadHip, float leadKnee,
        float trailHip, float trailKnee) {

    private static final float BLEND_TICKS = 5;
    private static final float TURNAROUND_TICK = 20;
    private static final float TRAVERSE_TICKS = TURNAROUND_TICK - BLEND_TICKS;

    static CitizenRehearsalModelPose sample(double rise, float age, float entityScale, float legScale) {
        if (!(age >= 0 && age < 2 * TURNAROUND_TICK) || !(entityScale > 0) || !(legScale > 0)) return null;
        float halfAge = Math.min(age, 2 * TURNAROUND_TICK - age);
        float blend = Math.min(1, halfAge / BLEND_TICKS);
        blend *= blend * (3 - 2 * blend);
        float progress = Math.clamp((halfAge - BLEND_TICKS) / TRAVERSE_TICKS, 0, 1);
        double pixelsPerBlock = 16.0 / entityScale;
        double legLength = CitizenBodyShape.VANILLA_SEGMENT_PIXELS * legScale / pixelsPerBlock;
        var solved = CitizenAscentRehearsal.visualPose(rise, progress, legLength).toOptional();
        if (solved.isEmpty()) return null;
        var pose = solved.orElseThrow();
        float leadHip = angle(pose.hip(), pose.leadKnee());
        float trailHip = angle(pose.hip(), pose.trailKnee());
        return new CitizenRehearsalModelPose(
                (float) ((legLength - pose.hip().y()) * pixelsPerBlock) * blend,
                (float) (-pose.hip().x() * pixelsPerBlock) * blend,
                leadHip * blend, (angle(pose.leadKnee(), pose.feet().lead()) - leadHip) * blend,
                trailHip * blend, (angle(pose.trailKnee(), pose.feet().trail()) - trailHip) * blend);
    }

    private static float angle(Feet top, Feet bottom) {
        return (float) Math.atan2(top.x() - bottom.x(), top.y() - bottom.y());
    }
}
