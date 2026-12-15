package io.github.f000nkkk.livingrealms.fabric;

import net.fabricmc.loader.api.FabricLoader;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageRequestPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageDeliveryPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.SurveyPageRequestHandler;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestHandler;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;

import io.github.f000nkkk.livingrealms.platform.minecraft.ui.UiStateTransport;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiStatePayload;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerWorldLifecycle;
import net.minecraft.server.MinecraftServer;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftPrivateTransportAuthority;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmCreativeTab;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.FoundingBlocks;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.ConstructionScaffold;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.RealmOverlayPayload;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.Registry;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.registries.BuiltInRegistries;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LivingRealmsMod implements ModInitializer {
    public static final String MOD_ID = LivingRealmsCore.MOD_ID;
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ENTITY_TYPE, CitizenEntities.KEY, CitizenEntities.create());
        FabricDefaultAttributeRegistry.register(CitizenEntities.type(), CitizenEntity.attributes());
        PayloadTypeRegistry.clientboundPlay().register(RealmOverlayPayload.TYPE, RealmOverlayPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(WandUiStatePayload.TYPE, WandUiStatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SurveyPageDeliveryPayload.TYPE, SurveyPageDeliveryPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SurveyPageRequestPayload.TYPE, SurveyPageRequestPayload.CODEC);
        var debug = MinecraftRealmZones.loadDebugConfig(FabricLoader.getInstance().getConfigDir());
        boolean trustedBaseline = FabricPrivateScaffoldPolicy.allowed(FabricLoader.getInstance().getAllMods());
        var zones = new MinecraftRealmZones((player, frame) -> {
            if (ServerPlayNetworking.canSend(player, RealmOverlayPayload.TYPE)) {
                ServerPlayNetworking.send(player, new RealmOverlayPayload(frame));
                return true;
            }
            return false;
        }, new UiStateTransport<>(player -> ServerPlayNetworking.canSend(player, WandUiStatePayload.TYPE),
                (player, snapshot) -> ServerPlayNetworking.send(player, new WandUiStatePayload(snapshot))), debug,
                trustedBaseline, MinecraftPrivateTransportAuthority.create(trustedBaseline));
        var requests = new WandUiRequestHandler<ServerGamePacketListenerImpl>(zones,
                player -> player.connection, ServerGamePacketListenerImpl::isAcceptingMessages);
        PayloadTypeRegistry.serverboundPlay().register(WandUiRequestPayload.TYPE, WandUiRequestPayload.CODEC);
        var surveyRequests = new SurveyPageRequestHandler<ServerGamePacketListenerImpl>(zones,
                player -> player.connection, ServerGamePacketListenerImpl::isAcceptingMessages, (player, page) -> {
                    if (ServerPlayNetworking.canSend(player, SurveyPageDeliveryPayload.TYPE)) {
                        ServerPlayNetworking.send(player, new SurveyPageDeliveryPayload(page));
                    }
                });
        ServerPlayConnectionEvents.INIT.register((listener, server) -> {
            ServerPlayNetworking.registerReceiver(listener, WandUiRequestPayload.TYPE,
                    (packet, context) -> requests.accept(context.player(), listener, packet.request()));
            ServerPlayNetworking.registerReceiver(listener, SurveyPageRequestPayload.TYPE,
                    (packet, context) -> surveyRequests.accept(context.player(), listener, packet.request()));
        });
        var wand = Registry.register(BuiltInRegistries.ITEM, RealmWandItem.KEY, new RealmWandItem(zones));
        Registry.register(BuiltInRegistries.BLOCK, ConstructionScaffold.KEY, ConstructionScaffold.create());
        var scaffolding = Registry.register(BuiltInRegistries.BLOCK, RealmScaffolding.BLOCK_KEY, RealmScaffolding.create());
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, RealmScaffoldClaim.KEY, RealmScaffoldClaim.type(scaffolding));
        var scaffoldingItem = Registry.register(BuiltInRegistries.ITEM, RealmScaffolding.ITEM_KEY, RealmScaffolding.item(scaffolding));
        var capital = Registry.register(BuiltInRegistries.BLOCK, FoundingBlocks.CAPITAL.blockKey(),
                FoundingBlocks.CAPITAL.create(zones));
        var capitalItem = Registry.register(BuiltInRegistries.ITEM, FoundingBlocks.CAPITAL.itemKey(),
                FoundingBlocks.CAPITAL.item(capital, zones));
        var settlement = Registry.register(BuiltInRegistries.BLOCK, FoundingBlocks.SETTLEMENT.blockKey(),
                FoundingBlocks.SETTLEMENT.create(zones));
        var settlementItem = Registry.register(BuiltInRegistries.ITEM, FoundingBlocks.SETTLEMENT.itemKey(),
                FoundingBlocks.SETTLEMENT.item(settlement, zones));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, RealmCreativeTab.KEY,
                RealmCreativeTab.create(FabricCreativeModeTab.builder(), () -> wand, () -> capitalItem, () -> settlementItem, () -> scaffoldingItem));
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) ->
                zones.allowFoundingBlockBreak(world, player, pos, state));
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> zones.register(dispatcher));
        var lifecycle = new ServerWorldLifecycle<MinecraftServer>(
                zones::start, zones::tick, zones::requestSave, zones::stop);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            lifecycle.start(server);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            lifecycle.tick(server);
        });
        ServerLifecycleEvents.AFTER_SAVE.register((server, flush, force) -> lifecycle.requestSave());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            lifecycle.stop(server);
        });
        if (debug.messages()) LOGGER.info("Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
