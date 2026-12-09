package io.github.f000nkkk.livingrealms.neoforge.client;

import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageRequestPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageDeliveryPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientSurveyChannel;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.entity.CitizenRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandClientUi;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandHudRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandKeyBindings;
import net.minecraft.client.KeyMapping;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiStatePayload;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientOverlay;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.MinecraftClientPacketScope;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.RealmOverlayPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

/** Physically client-only event registration; payload callbacks run on the client main thread. */
@EventBusSubscriber(modid = LivingRealmsCore.MOD_ID, value = Dist.CLIENT)
public final class LivingRealmsClient {

    private static final RealmClientSurveyChannel SURVEY = new RealmClientSurveyChannel(request -> {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null || !connection.hasChannel(SurveyPageRequestPayload.TYPE)) {
            return false;
        }
        ClientPacketDistributor.sendToServer(new SurveyPageRequestPayload(request));
        return true;
    });

    private static final RealmClientOverlay OVERLAY = new RealmClientOverlay();
    private static final WandClientUi WAND_UI = new WandClientUi(request -> {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null || !connection.hasChannel(WandUiRequestPayload.TYPE)) {
            return false;
        }
        ClientPacketDistributor.sendToServer(new WandUiRequestPayload(request));
        return true;
    });

    private static final KeyMapping.Category KEY_CATEGORY = new KeyMapping.Category(WandKeyBindings.CATEGORY_ID);
    private static final WandKeyBindings KEYS = new WandKeyBindings(WAND_UI, KEY_CATEGORY);
    private static final WandHudRenderer HUD = new WandHudRenderer(WAND_UI, KEYS);

    private LivingRealmsClient() {}

    @SubscribeEvent
    public static void registerCitizenRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CitizenEntities.type(), CitizenRenderer::new);
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.registerCategory(KEY_CATEGORY);
        KEYS.register(event::register);
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (KEYS.scroll(event.getAccumulatedScrollY())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void registerHud(RegisterGuiLayersEvent event) {
        event.registerAboveAll(WandHudRenderer.ID, HUD::extract);
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(SurveyPageDeliveryPayload.TYPE,
                (payload, context) -> SURVEY.accept(payload.delivery(), context.connection()));
        event.register(RealmOverlayPayload.TYPE, (payload, context) -> {
            if (MinecraftClientPacketScope.accepts(context.connection())) {
                OVERLAY.accept(payload.frame());
            }
        });
        event.register(WandUiStatePayload.TYPE, (payload, context) -> {
            if (MinecraftClientPacketScope.accepts(context.connection())) {
                WAND_UI.accept(payload.delivery());
            }
        });
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        WAND_UI.tick(client);
        OVERLAY.tick(client, WAND_UI, SURVEY);
        KEYS.tick(Minecraft.getInstance());
    }

    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        SURVEY.clear();
        OVERLAY.clear();
        WAND_UI.disconnect();
    }
}
