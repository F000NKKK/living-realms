package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenHomeRest;
import net.minecraft.server.level.ServerLevel;

/** Read the native 26.3 dimension clock, never the resettable mod session tick. */
public final class MinecraftCitizenDaylight {
    private MinecraftCitizenDaylight() {}

    public static boolean night(ServerLevel level) {
        var type = level.dimensionType();
        if (type.hasFixedTime() || !type.hasSkyLight()) return false;
        return type.defaultClock().map(clock -> CitizenHomeRest.night(
                level.getServer().clockManager().getInstance(clock).totalTicks())).orElse(false);
    }
}
