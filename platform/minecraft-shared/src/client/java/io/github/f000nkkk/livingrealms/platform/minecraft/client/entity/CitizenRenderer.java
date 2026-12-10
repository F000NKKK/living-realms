package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

/** Shared renderer. Experimental layers use a fixed resource catalog, never per-citizen textures. */
public final class CitizenRenderer extends HumanoidMobRenderer<CitizenEntity, CitizenRenderer.State,
        HumanoidModel<CitizenRenderer.State>> {
    private static final String SKIN_DIRECTORY = "textures/entity/citizen/";
    private static final List<Identifier> SKINS = List.of(skin("green"), skin("blue"), skin("ochre"));
    private static final float SHADOW_RADIUS = 0.4F;
    private static final int TEXTURE_SIZE = 64;
    private static final float LAYER_SPACING = 0.035F;
    private static final int WHITE = 0xffffffff;
    private static final CitizenVisualStyle.Layer[] LAYERS = CitizenVisualStyle.Layer.values();
    private static final Identifier[][] TEXTURES = catalog();
    private static final boolean MODULAR_APPEARANCE = ExperimentalFeatures.enabled();

    public static final class State extends HumanoidRenderState {
        private int skinIndex;
        private int visualKey = CitizenVisualStyle.NO_STYLE;
    }

    public CitizenRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), SHADOW_RADIUS);
        if (MODULAR_APPEARANCE) {
            for (var layer : LAYERS) {
                if (layer != CitizenVisualStyle.Layer.SKIN) addLayer(new TextureLayer(this, layer));
            }
        }
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(CitizenEntity entity, State state, float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        state.visualKey = CitizenVisualStyle.NO_STYLE;
        state.skinIndex = Math.floorMod(entity.getUUID().hashCode(), SKINS.size());
        if (entity.hasAppearance()) {
            var genome = entity.visualGenome();
            state.skinIndex = genome.phenotype(CitizenGenetics.Locus.HAIR) % SKINS.size();
            if (MODULAR_APPEARANCE) {
                state.visualKey = entity.visualStyleKey();
            }
        }
    }

    @Override
    public Identifier getTextureLocation(State state) {
        return state.visualKey == CitizenVisualStyle.NO_STYLE
                ? SKINS.get(state.skinIndex) : texture(state, CitizenVisualStyle.Layer.SKIN);
    }

    private static Identifier texture(State state, CitizenVisualStyle.Layer layer) {
        return TEXTURES[layer.ordinal()][CitizenVisualStyle.variant(state.visualKey, layer)];
    }

    private static Identifier[][] catalog() {
        var result = new Identifier[LAYERS.length][CitizenVisualStyle.VARIANTS];
        for (var layer : LAYERS) {
            for (int variant = 0; variant < CitizenVisualStyle.VARIANTS; variant++) {
                result[layer.ordinal()][variant] = skin("layers/" + layer.name().toLowerCase(Locale.ROOT) + "/" + variant);
            }
        }
        return result;
    }

    private static Identifier skin(String name) {
        return Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, SKIN_DIRECTORY + name + ".png");
    }

    private static final class TextureLayer extends RenderLayer<State, HumanoidModel<State>> {
        private final CitizenVisualStyle.Layer layer;
        private final HumanoidModel<State> model;

        private TextureLayer(CitizenRenderer parent, CitizenVisualStyle.Layer layer) {
            super(parent);
            this.layer = layer;
            var mesh = PlayerModel.createMesh(new CubeDeformation(LAYER_SPACING * layer.ordinal()), false);
            model = new HumanoidModel<>(LayerDefinition.create(mesh, TEXTURE_SIZE, TEXTURE_SIZE).bakeRoot());
        }

        @Override
        public void submit(PoseStack pose, SubmitNodeCollector collector, int light, State state,
                float yRot, float xRot) {
            if (state.visualKey == CitizenVisualStyle.NO_STYLE || state.isInvisible) return;
            if ((layer == CitizenVisualStyle.Layer.COAT || layer == CitizenVisualStyle.Layer.APRON)
                    && CitizenVisualStyle.variant(state.visualKey, layer) == 0) return;
            coloredCutoutModelCopyLayerRender(model, texture(state, layer), pose, collector, light,
                    state, WHITE, layer.ordinal());
        }
    }
}
