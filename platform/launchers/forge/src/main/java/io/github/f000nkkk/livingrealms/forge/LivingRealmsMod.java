package io.github.f000nkkk.livingrealms.forge;

import net.minecraftforge.fml.loading.FMLPaths;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.SurveyPageRequestHandler;
import io.github.f000nkkk.livingrealms.forge.network.ForgeSurveyNetwork;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestHandler;

import io.github.f000nkkk.livingrealms.platform.minecraft.ui.UiStateTransport;
import io.github.f000nkkk.livingrealms.forge.network.ForgeWandUiNetwork;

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
import io.github.f000nkkk.livingrealms.forge.client.LivingRealmsClient;
import io.github.f000nkkk.livingrealms.forge.network.ForgeOverlayNetwork;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.common.util.Result;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.Connection;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.slf4j.LoggerFactory;

@Mod(LivingRealmsCore.MOD_ID)
public final class LivingRealmsMod {
    public LivingRealmsMod(FMLJavaModLoadingContext context) {
        var network = new ForgeOverlayNetwork(FMLEnvironment.dist == Dist.CLIENT
                ? LivingRealmsClient.register() : (frame, connection) -> {});
        var wandNetwork = new ForgeWandUiNetwork(FMLEnvironment.dist == Dist.CLIENT
                ? LivingRealmsClient::acceptWandUi : (state, connection) -> {});
        var surveyNetwork = new ForgeSurveyNetwork(FMLEnvironment.dist == Dist.CLIENT
                ? LivingRealmsClient::acceptSurvey : (page, connection) -> {});
        var debug = MinecraftRealmZones.loadDebugConfig(FMLPaths.CONFIGDIR.get());
        var zones = new MinecraftRealmZones(network,
                new UiStateTransport<>(wandNetwork::supports, wandNetwork::send), debug);
        var wandRequests = ForgeWandUiNetwork.registerRequests(new WandUiRequestHandler<Connection>(zones,
                player -> player.connection.getConnection(), Connection::isConnected));
        var surveyRequests = ForgeSurveyNetwork.registerRequests(new SurveyPageRequestHandler<Connection>(zones,
                player -> player.connection.getConnection(), Connection::isConnected, surveyNetwork::send));
        if (FMLEnvironment.dist == Dist.CLIENT) {
            LivingRealmsClient.registerSurvey(surveyRequests);
            LivingRealmsClient.registerWandUi(wandRequests);
        }
        var entities = DeferredRegister.create(Registries.ENTITY_TYPE, LivingRealmsCore.MOD_ID);
        entities.register(CitizenEntities.PATH, CitizenEntities::create);
        entities.register(context.getModBusGroup());
        EntityAttributeCreationEvent.BUS.addListener(event ->
                event.put(CitizenEntities.type(), CitizenEntity.attributes().build()));
        if (FMLEnvironment.dist == Dist.CLIENT) {
            LivingRealmsClient.registerCitizenRenderer();
        }
        var blocks = DeferredRegister.create(Registries.BLOCK, LivingRealmsCore.MOD_ID);
        blocks.register(ConstructionScaffold.PATH, ConstructionScaffold::create);
        var scaffolding = blocks.register(RealmScaffolding.PATH, RealmScaffolding::create);
        var capital = blocks.register(FoundingBlocks.CAPITAL.path(), () -> FoundingBlocks.CAPITAL.create(zones));
        var settlement = blocks.register(FoundingBlocks.SETTLEMENT.path(), () -> FoundingBlocks.SETTLEMENT.create(zones));
        blocks.register(context.getModBusGroup());
        var blockEntities = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, LivingRealmsCore.MOD_ID);
        blockEntities.register(RealmScaffoldClaim.PATH, () -> RealmScaffoldClaim.type(scaffolding.get()));
        blockEntities.register(context.getModBusGroup());
        var items = DeferredRegister.create(Registries.ITEM, LivingRealmsCore.MOD_ID);
        var scaffoldingItem = items.register(RealmScaffolding.PATH, () -> RealmScaffolding.item(scaffolding.get()));
        var wand = items.register(RealmWandItem.PATH, () -> new RealmWandItem(zones));
        var capitalItem = items.register(FoundingBlocks.CAPITAL.path(), () -> FoundingBlocks.CAPITAL.item(capital.get(), zones));
        var settlementItem = items.register(FoundingBlocks.SETTLEMENT.path(),
                () -> FoundingBlocks.SETTLEMENT.item(settlement.get(), zones));
        items.register(context.getModBusGroup());
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, LivingRealmsCore.MOD_ID);
        tabs.register(RealmCreativeTab.PATH, () -> RealmCreativeTab.create(CreativeModeTab.builder(), wand::get,
                capitalItem::get, settlementItem::get, scaffoldingItem::get));
        tabs.register(context.getModBusGroup());
        BlockEvent.BreakEvent.BUS.addListener(event -> {
            if (!zones.allowFoundingBlockBreak(event.getLevel(), event.getPlayer(), event.getPos(), event.getState())) {
                event.setResult(Result.DENY);
            }
        });
        RegisterCommandsEvent.BUS.addListener(event -> zones.register(event.getDispatcher()));
        var lifecycle = new ServerWorldLifecycle<MinecraftServer>(
                zones::start, zones::tick, zones::requestSave, zones::stop);
        ServerStartedEvent.BUS.addListener(event -> {
            lifecycle.start(event.getServer());
        });
        TickEvent.ServerTickEvent.Post.BUS.addListener(event -> {
            lifecycle.tick(event.server());
        });
        LevelEvent.Save.BUS.addListener(event -> {
            if (event.getLevel() instanceof ServerLevel) {
                lifecycle.requestSave();
            }
        });
        ServerStoppingEvent.BUS.addListener(event -> {
            lifecycle.stop(event.getServer());
        });
        if (debug.messages()) LoggerFactory.getLogger(LivingRealmsCore.MOD_ID).info(
                "Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
