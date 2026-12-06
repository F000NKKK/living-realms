package io.github.f000nkkk.livingrealms.forge;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.LoggerFactory;

@Mod(LivingRealmsCore.MOD_ID)
public final class LivingRealmsMod {
    public LivingRealmsMod() {
        LoggerFactory.getLogger(LivingRealmsCore.MOD_ID).info(
                "Living Realms core initialized (schema {})", LivingRealmsCore.SCHEMA_VERSION);
    }
}
