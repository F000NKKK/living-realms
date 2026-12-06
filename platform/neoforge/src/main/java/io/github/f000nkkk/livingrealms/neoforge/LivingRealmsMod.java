package io.github.f000nkkk.livingrealms.neoforge;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerSimulationLifecycle;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.LoggerFactory;

@Mod(LivingRealmsCore.MOD_ID)
public final class LivingRealmsMod {
    public LivingRealmsMod() {
        var lifecycle = new ServerSimulationLifecycle();
        var zones = new MinecraftRealmZones();
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> zones.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            zones.start(event.getServer());
            lifecycle.start();
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            lifecycle.tick();
            zones.tick(event.getServer());
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> {
            try {
                zones.stop();
            } finally {
                lifecycle.stop();
            }
        });
        LoggerFactory.getLogger(LivingRealmsCore.MOD_ID).info(
                "Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
