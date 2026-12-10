package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.PartDefinition;

/** Extra boxes belong to the existing, reusable tinted hair pass, not collision. */
final class FemaleCitizenHair {
    static final String BOB = "living_realms_bob";
    static final String LONG = "living_realms_long_hair";

    private FemaleCitizenHair() {}

    static void attach(PartDefinition head) {
        head.addOrReplaceChild(BOB, CubeListBuilder.create()
                .texOffs(0, 24).addBox(-4, -7, 3.2F, 8, 8, 2)
                .texOffs(24, 24).addBox(-4.45F, -5, -1.75F, 2, 6, 6)
                .texOffs(44, 24).addBox(2.45F, -5, -1.75F, 2, 6, 6), PartPose.ZERO);
        head.addOrReplaceChild(LONG, LongVoxelHair.bake(), PartPose.ZERO);
    }
}
