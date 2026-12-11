package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;

/** Converts sagittal world targets into the wide humanoid model's Y-down, Z-back coordinates. */
record CitizenRehearsalModelPose(float down, float back, float leadHip, float leadKnee,
        float trailHip, float trailKnee) {

    private static final float TURNAROUND_TICK = CitizenAscentRehearsal.VISUAL_REHEARSAL_TICKS / 2F;

    static CitizenRehearsalModelPose sample(double rise, float age, float entityScale, float legScale) {
        if (!(age >= 0 && age < 2 * TURNAROUND_TICK) || !(entityScale > 0) || !(legScale > 0)) return null;
        float halfAge = Math.min(age, 2 * TURNAROUND_TICK - age);
        double progress = halfAge / TURNAROUND_TICK;
        double pixelsPerBlock = 16.0 / entityScale;
        double legLength = CitizenBodyShape.VANILLA_SEGMENT_PIXELS * legScale / pixelsPerBlock;
        var solved = CitizenAscentRehearsal.visualPose(rise, progress, legLength).toOptional();
        if (solved.isEmpty()) return null;
        var pose = solved.orElseThrow();
        float leadHip = angle(pose.hip(), pose.leadKnee());
        float trailHip = angle(pose.hip(), pose.trailKnee());
        return new CitizenRehearsalModelPose(
                (float) ((legLength - pose.hip().y()) * pixelsPerBlock),
                (float) (-pose.hip().x() * pixelsPerBlock),
                leadHip, (angle(pose.leadKnee(), pose.feet().lead()) - leadHip),
                trailHip, (angle(pose.trailKnee(), pose.feet().trail()) - trailHip));
    }

    private static float angle(Feet top, Feet bottom) {
        return (float) Math.atan2(top.x() - bottom.x(), top.y() - bottom.y());
    }
}
