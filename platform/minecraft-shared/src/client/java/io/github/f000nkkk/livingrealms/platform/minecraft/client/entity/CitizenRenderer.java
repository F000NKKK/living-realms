package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.npc.VillagerModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.resources.Identifier;

/** Temporary vanilla geometry and texture, shared by the client adapters. */
public final class CitizenRenderer extends MobRenderer<CitizenEntity, VillagerRenderState, VillagerModel> {

    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("minecraft",
            "textures/entity/villager/villager.png");
    private static final float SHADOW_RADIUS = 0.4F;

    public CitizenRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel(context.bakeLayer(ModelLayers.VILLAGER)), SHADOW_RADIUS);
    }

    @Override
    public VillagerRenderState createRenderState() {
        return new VillagerRenderState();
    }

    @Override
    public Identifier getTextureLocation(VillagerRenderState state) {
        return TEXTURE;
    }
}
