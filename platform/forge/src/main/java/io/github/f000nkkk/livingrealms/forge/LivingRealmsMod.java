package io.github.f000nkkk.livingrealms.forge;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerSimulationLifecycle;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.slf4j.LoggerFactory;

@Mod(LivingRealmsCore.MOD_ID)
public final class LivingRealmsMod {
    public LivingRealmsMod() {
        var lifecycle = new ServerSimulationLifecycle();
        var zones = new MinecraftRealmZones();
        RegisterCommandsEvent.BUS.addListener(event -> zones.register(event.getDispatcher()));
        ServerStartedEvent.BUS.addListener(event -> {
            zones.start(event.getServer());
            lifecycle.start();
        });
        TickEvent.ServerTickEvent.Post.BUS.addListener(event -> {
            lifecycle.tick();
            zones.tick(event.getServer());
        });
        ServerStoppingEvent.BUS.addListener(event -> {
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
