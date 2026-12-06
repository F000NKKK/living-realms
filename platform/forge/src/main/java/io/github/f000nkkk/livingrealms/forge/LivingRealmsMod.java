package io.github.f000nkkk.livingrealms.forge;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerSimulationLifecycle;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.slf4j.LoggerFactory;

@Mod(LivingRealmsCore.MOD_ID)
public final class LivingRealmsMod {
    public LivingRealmsMod() {
        var lifecycle = new ServerSimulationLifecycle();
        ServerStartedEvent.BUS.addListener(event -> lifecycle.start());
        TickEvent.ServerTickEvent.Post.BUS.addListener(event -> lifecycle.tick());
        ServerStoppingEvent.BUS.addListener(event -> lifecycle.stop());
        LoggerFactory.getLogger(LivingRealmsCore.MOD_ID).info(
                "Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
