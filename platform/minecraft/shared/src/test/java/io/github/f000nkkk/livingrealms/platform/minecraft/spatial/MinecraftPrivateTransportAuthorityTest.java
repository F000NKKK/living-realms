package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftPrivateTransportAuthorityTest {
    @Test void refusesUnaccountedModsAndNonPrivateWorlds() {
        assertSame(MinecraftTransportAuthority.NONE, MinecraftPrivateTransportAuthority.create(false));
        assertInstanceOf(MinecraftPrivateTransportAuthority.class, MinecraftPrivateTransportAuthority.create(true));
        assertTrue(MinecraftPrivateTransportAuthority.privateWorld(true, true, false, false));
        assertFalse(MinecraftPrivateTransportAuthority.privateWorld(false, true, false, false));
        assertFalse(MinecraftPrivateTransportAuthority.privateWorld(true, false, false, false));
        assertFalse(MinecraftPrivateTransportAuthority.privateWorld(true, true, true, false));
        assertFalse(MinecraftPrivateTransportAuthority.privateWorld(true, true, false, true));
    }
}
