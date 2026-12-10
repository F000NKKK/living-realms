package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.PartDefinition;

/** Extra boxes belong to the existing, reusable tinted hair pass, not collision. */
final class FemaleCitizenHair {
    static final String BOB = "living_realms_bob";
    static final String LONG = "living_realms_long_hair";

    private static final String LEFT_LOCK = "left_lock";
    private static final String RIGHT_LOCK = "right_lock";
    private static final int LOCK_PIVOT_Z = 5;

    private FemaleCitizenHair() {}

    static void poseLocks(ModelPart hair, LongHairMotion.Pose motion) {
        var left = hair.getChild(LEFT_LOCK);
        var right = hair.getChild(RIGHT_LOCK);
        left.xRot = motion.pitch() * 0.8F;
        right.xRot = motion.pitch();
        left.zRot = motion.roll() * 0.85F;
        right.zRot = motion.roll();
    }

    static void attach(PartDefinition head) {
        head.addOrReplaceChild(BOB, CubeListBuilder.create()
                .texOffs(0, 24).addBox(-4, -7, 3.2F, 8, 8, 2)
                .texOffs(24, 24).addBox(-4.45F, -5, -1.75F, 2, 6, 6)
                .texOffs(44, 24).addBox(2.45F, -5, -1.75F, 2, 6, 6), PartPose.ZERO);
        var longHair = head.addOrReplaceChild(LONG, LongVoxelHair.bakeSection(0, 0, 0, 0), PartPose.ZERO);
        for (int side : new int[]{-1, 1}) {
            int pivotX = side * 2;
            longHair.addOrReplaceChild(side < 0 ? LEFT_LOCK : RIGHT_LOCK,
                    LongVoxelHair.bakeSection(side, pivotX, 1, LOCK_PIVOT_Z),
                    PartPose.offset(pivotX, 1, LOCK_PIVOT_Z));
        }
    }
}
