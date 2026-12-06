package io.github.f000nkkk.livingrealms.fabric;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LivingRealmsMod implements ModInitializer {
    public static final String MOD_ID = LivingRealmsCore.MOD_ID;
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
