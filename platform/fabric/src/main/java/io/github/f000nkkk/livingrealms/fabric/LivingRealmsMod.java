package io.github.f000nkkk.livingrealms.fabric;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerSimulationLifecycle;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LivingRealmsMod implements ModInitializer {
    public static final String MOD_ID = LivingRealmsCore.MOD_ID;
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        var lifecycle = new ServerSimulationLifecycle();
        ServerLifecycleEvents.SERVER_STARTED.register(server -> lifecycle.start());
        ServerTickEvents.END_SERVER_TICK.register(server -> lifecycle.tick());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> lifecycle.stop());
        LOGGER.info("Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
