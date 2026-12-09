package io.github.f000nkkk.livingrealms.fabric.client;

import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageRequestPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageDeliveryPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientSurveyChannel;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.entity.CitizenRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandClientUi;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandHudRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandKeyBindings;
import net.minecraft.client.KeyMapping;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiStatePayload;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientOverlay;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.MinecraftClientPacketScope;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.RealmOverlayPayload;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.client.player.ClientHotbarScrollEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class LivingRealmsClient implements ClientModInitializer {

    private final RealmClientSurveyChannel survey = new RealmClientSurveyChannel(request -> {
        if (!ClientPlayNetworking.canSend(SurveyPageRequestPayload.TYPE)) {
            return false;
        }
        ClientPlayNetworking.send(new SurveyPageRequestPayload(request));
        return true;
    });

    private final RealmClientOverlay overlay = new RealmClientOverlay();
    private final WandClientUi wandUi = new WandClientUi(request -> {
        if (!ClientPlayNetworking.canSend(WandUiRequestPayload.TYPE)) {
            return false;
        }
        ClientPlayNetworking.send(new WandUiRequestPayload(request));
        return true;
    });

    @Override
    public void onInitializeClient() {
        EntityRenderers.register(CitizenEntities.type(), CitizenRenderer::new);
        var keys = new WandKeyBindings(wandUi, KeyMapping.Category.register(WandKeyBindings.CATEGORY_ID));
        keys.register(KeyMappingHelper::registerKeyMapping);
        ClientHotbarScrollEvents.ALLOW.register((inventory, current, next, horizontal, vertical) ->
                !keys.scroll(vertical));
        var hud = new WandHudRenderer(wandUi, keys);
        HudElementRegistry.addLast(WandHudRenderer.ID, hud::extract);
        ClientPlayNetworking.registerGlobalReceiver(RealmOverlayPayload.TYPE,
                (payload, context) -> {
                    if (MinecraftClientPacketScope.accepts(context.player().connection.getConnection())) {
                        overlay.accept(payload.frame());
                    }
                });
        ClientPlayNetworking.registerGlobalReceiver(WandUiStatePayload.TYPE,
                (payload, context) -> {
                    if (MinecraftClientPacketScope.accepts(context.player().connection.getConnection())) {
                        wandUi.accept(payload.delivery());
                    }
                });
        ClientPlayNetworking.registerGlobalReceiver(SurveyPageDeliveryPayload.TYPE,
                (payload, context) -> survey.accept(payload.delivery(), context.player().connection.getConnection()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            survey.clear();
            overlay.clear();
            wandUi.disconnect();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            wandUi.tick(client);
            overlay.tick(client, wandUi, survey);
        });
        ClientTickEvents.END_CLIENT_TICK.register(keys::tick);
    }
}
