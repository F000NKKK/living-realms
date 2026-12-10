package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

/** Human-shaped citizen with local, genome-stable clothing/skin and vanilla humanoid animation. */
public final class CitizenRenderer extends HumanoidMobRenderer<CitizenEntity, CitizenRenderer.State,
        HumanoidModel<CitizenRenderer.State>> {

    private static final String SKIN_DIRECTORY = "textures/entity/citizen/";
    private static final List<Identifier> SKINS = List.of(
            skin("green"), skin("blue"), skin("ochre"));
    private static final float SHADOW_RADIUS = 0.4F;

    public static final class State extends HumanoidRenderState {
        private int skinIndex;
    }

    public CitizenRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), SHADOW_RADIUS);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(CitizenEntity entity, State state, float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        state.skinIndex = entity.hasAppearance()
                ? entity.visualGenome().phenotype(CitizenGenetics.Locus.HAIR) % SKINS.size()
                : Math.floorMod(entity.getUUID().hashCode(), SKINS.size());
    }

    @Override
    public Identifier getTextureLocation(State state) {
        return SKINS.get(state.skinIndex);
    }

    private static Identifier skin(String name) {
        return Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, SKIN_DIRECTORY + name + ".png");
    }
}
