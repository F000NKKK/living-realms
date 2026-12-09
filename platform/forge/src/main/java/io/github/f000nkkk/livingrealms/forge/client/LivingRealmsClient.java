package io.github.f000nkkk.livingrealms.forge.client;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientSurveyChannel;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.entity.CitizenRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageRequestPayload;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyExchange;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraftforge.network.Channel;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandClientUi;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandHudRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand.WandKeyBindings;
import net.minecraft.client.KeyMapping;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.RealmClientOverlay;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.MinecraftClientPacketScope;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;

/** Loaded only on the physical client. Network callbacks arrive on the main thread. */
public final class LivingRealmsClient {

    private LivingRealmsClient() {}

    private static WandClientUi wandUi;
    private static RealmClientSurveyChannel survey;
    private static RealmClientOverlay overlay;

    public static void registerCitizenRenderer() {
        EntityRenderersEvent.RegisterRenderers.BUS.addListener(event ->
                event.registerEntityRenderer(CitizenEntities.type(), CitizenRenderer::new));
    }

    public static void registerSurvey(Channel<CustomPacketPayload> requests) {
        survey = new RealmClientSurveyChannel(request -> {
            var listener = Minecraft.getInstance().getConnection();
            if (listener == null || !requests.isRemotePresent(listener.getConnection())) {
                return false;
            }
            requests.send(new SurveyPageRequestPayload(request), listener.getConnection());
            return true;
        });
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> survey.clear());
    }

    public static void acceptSurvey(SurveyExchange.Reply delivery, Connection origin) {
        if (survey != null) {
            survey.accept(delivery, origin);
        }
    }

    public static void registerWandUi(Channel<CustomPacketPayload> requests) {
        wandUi = new WandClientUi(request -> {
            var listener = Minecraft.getInstance().getConnection();
            if (listener == null || !requests.isRemotePresent(listener.getConnection())) {
                return false;
            }
            requests.send(new WandUiRequestPayload(request), listener.getConnection());
            return true;
        });
        var keys = new WandKeyBindings(wandUi, KeyMapping.Category.register(WandKeyBindings.CATEGORY_ID));
        RegisterKeyMappingsEvent.BUS.addListener(event -> keys.register(event::register));
        InputEvent.MouseScrollingEvent.BUS.addListener(event -> {
            return keys.scroll(event.getDeltaY());
        });
        var hud = new WandHudRenderer(wandUi, keys);
        AddGuiOverlayLayersEvent.BUS.addListener(event ->
                event.getLayeredDraw().add(WandHudRenderer.ID, hud::extract));
        TickEvent.ClientTickEvent.Post.BUS.addListener(event -> {
            var client = Minecraft.getInstance();
            wandUi.tick(client);
            overlay.tick(client, wandUi, survey);
            keys.tick(client);
        });
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> wandUi.disconnect());
    }

    public static void acceptWandUi(WandUiDelivery state, Connection connection) {
        if (MinecraftClientPacketScope.accepts(connection)) {
            wandUi.accept(state);
        }
    }

    public static BiConsumer<ZoneOverlayFrame, Connection> register() {
        overlay = new RealmClientOverlay();
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> overlay.clear());
        return (frame, connection) -> {
            if (MinecraftClientPacketScope.accepts(connection)) {
                overlay.accept(frame);
            }
        };
    }
}
