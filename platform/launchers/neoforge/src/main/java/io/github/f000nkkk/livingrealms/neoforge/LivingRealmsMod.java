package io.github.f000nkkk.livingrealms.neoforge;

import net.neoforged.fml.loading.FMLPaths;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageRequestPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageDeliveryPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.SurveyPageRequestHandler;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestHandler;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.Connection;

import io.github.f000nkkk.livingrealms.platform.minecraft.ui.UiStateTransport;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiStatePayload;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntities;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerWorldLifecycle;
import net.minecraft.server.MinecraftServer;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmCreativeTab;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.FoundingBlocks;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.ConstructionScaffold;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.RealmOverlayPayload;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.LoggerFactory;

@Mod(LivingRealmsCore.MOD_ID)
public final class LivingRealmsMod {
    private static final String PLAY_PROTOCOL_VERSION = "1";

    public LivingRealmsMod(IEventBus modBus) {
        var debug = MinecraftRealmZones.loadDebugConfig(FMLPaths.CONFIGDIR.get());
        var zones = new MinecraftRealmZones((player, frame) -> {
            if (!player.connection.hasChannel(RealmOverlayPayload.TYPE)) {
                return false;
            }
            PacketDistributor.sendToPlayer(player, new RealmOverlayPayload(frame));
            return true;
        }, new UiStateTransport<>(player -> player.connection.hasChannel(WandUiStatePayload.TYPE),
                (player, snapshot) -> PacketDistributor.sendToPlayer(player, new WandUiStatePayload(snapshot))), debug);
        var requests = new WandUiRequestHandler<Connection>(zones,
                player -> player.connection.getConnection(), Connection::isConnected);
        var surveyRequests = new SurveyPageRequestHandler<Connection>(zones,
                player -> player.connection.getConnection(), Connection::isConnected, (player, page) -> {
                    if (player.connection.hasChannel(SurveyPageDeliveryPayload.TYPE)) {
                        PacketDistributor.sendToPlayer(player, new SurveyPageDeliveryPayload(page));
                    }
                });
        modBus.addListener((RegisterPayloadHandlersEvent event) ->
                event.registrar(PLAY_PROTOCOL_VERSION).optional().executesOn(HandlerThread.MAIN)
                        .playToClient(RealmOverlayPayload.TYPE, RealmOverlayPayload.CODEC)
                        .playToClient(WandUiStatePayload.TYPE, WandUiStatePayload.CODEC)
                        .playToClient(SurveyPageDeliveryPayload.TYPE, SurveyPageDeliveryPayload.CODEC)
                        .playToServer(SurveyPageRequestPayload.TYPE, SurveyPageRequestPayload.CODEC, (packet, context) -> {
                            if (context.player() instanceof ServerPlayer player) {
                                surveyRequests.accept(player, context.connection(), packet.request());
                            }
                        })
                        .playToServer(WandUiRequestPayload.TYPE, WandUiRequestPayload.CODEC, (packet, context) -> {
                            if (context.player() instanceof ServerPlayer player) {
                                requests.accept(player, context.connection(), packet.request());
                            }
                        }));
        var entities = DeferredRegister.create(Registries.ENTITY_TYPE, LivingRealmsCore.MOD_ID);
        entities.register(CitizenEntities.PATH, CitizenEntities::create);
        entities.register(modBus);
        modBus.addListener((EntityAttributeCreationEvent event) ->
                event.put(CitizenEntities.type(), CitizenEntity.attributes().build()));
        var blocks = DeferredRegister.create(Registries.BLOCK, LivingRealmsCore.MOD_ID);
        blocks.register(ConstructionScaffold.PATH, ConstructionScaffold::create);
        var scaffolding = blocks.register(RealmScaffolding.PATH, RealmScaffolding::create);
        var capital = blocks.register(FoundingBlocks.CAPITAL.path(), () -> FoundingBlocks.CAPITAL.create(zones));
        var settlement = blocks.register(FoundingBlocks.SETTLEMENT.path(), () -> FoundingBlocks.SETTLEMENT.create(zones));
        blocks.register(modBus);
        var blockEntities = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, LivingRealmsCore.MOD_ID);
        blockEntities.register(RealmScaffoldClaim.PATH, () -> RealmScaffoldClaim.type(scaffolding.get()));
        blockEntities.register(modBus);
        var items = DeferredRegister.create(Registries.ITEM, LivingRealmsCore.MOD_ID);
        var scaffoldingItem = items.register(RealmScaffolding.PATH, () -> RealmScaffolding.item(scaffolding.get()));
        var wand = items.register(RealmWandItem.PATH, () -> new RealmWandItem(zones));
        var capitalItem = items.register(FoundingBlocks.CAPITAL.path(), () -> FoundingBlocks.CAPITAL.item(capital.get(), zones));
        var settlementItem = items.register(FoundingBlocks.SETTLEMENT.path(),
                () -> FoundingBlocks.SETTLEMENT.item(settlement.get(), zones));
        items.register(modBus);
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, LivingRealmsCore.MOD_ID);
        tabs.register(RealmCreativeTab.PATH, () -> RealmCreativeTab.create(CreativeModeTab.builder(), wand::get,
                capitalItem::get, settlementItem::get, scaffoldingItem::get));
        tabs.register(modBus);
        NeoForge.EVENT_BUS.addListener((BreakBlockEvent event) -> {
            if (!zones.allowFoundingBlockBreak(event.getLevel(), event.getPlayer(), event.getPos(), event.getState())) {
                event.setCanceled(true);
                event.setNotifyClient(true);
            }
        });
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> zones.register(event.getDispatcher()));
        var lifecycle = new ServerWorldLifecycle<MinecraftServer>(
                zones::start, zones::tick, zones::requestSave, zones::stop);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            lifecycle.start(event.getServer());
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            lifecycle.tick(event.getServer());
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Save event) -> {
            if (event.getLevel() instanceof ServerLevel) {
                lifecycle.requestSave();
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> {
            lifecycle.stop(event.getServer());
        });
        if (debug.messages()) LoggerFactory.getLogger(LivingRealmsCore.MOD_ID).info(
                "Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
