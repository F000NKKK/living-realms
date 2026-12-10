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
        head.addOrReplaceChild(LONG, CubeListBuilder.create()
                .texOffs(0, 24).addBox(-4, -7, 3.2F, 8, 10, 2)
                .texOffs(24, 24).addBox(-4.45F, -5, -0.75F, 2, 6, 5)
                .texOffs(44, 24).addBox(2.45F, -5, -0.75F, 2, 6, 5)
                // One connected sweep: the distal step is slightly shallower
                // in height and reaches past the same side of the part.
                .texOffs(0, 40).addBox(0.05F, -8.25F, -4.65F, 4, 2, 1)
                .texOffs(14, 40).addBox(1.05F, -6.75F, -4.75F, 3, 1, 1)
                .texOffs(0, 48).addBox(-3.9F, 2.5F, 3.5F, 3, 5, 2)
                .texOffs(16, 48).addBox(0.9F, 2.5F, 3.5F, 3, 4, 2)
                .texOffs(32, 48).addBox(-4.45F, 0.5F, 3.7F, 2, 4, 2)
                .texOffs(44, 48).addBox(2.45F, 0.5F, 3.7F, 2, 3, 2), PartPose.ZERO);
    }
}
