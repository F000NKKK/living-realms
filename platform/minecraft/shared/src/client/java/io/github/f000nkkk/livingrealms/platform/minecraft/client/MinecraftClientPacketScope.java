package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import io.github.f000nkkk.livingrealms.platform.ui.ClientPacketScope;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;

/** Shared loader ingress gate. Call on the Minecraft client thread before processing payloads. */
public final class MinecraftClientPacketScope {
    private MinecraftClientPacketScope() {}

    public static boolean accepts(Connection source) {
        var listener = Minecraft.getInstance().getConnection();
        return listener != null && ClientPacketScope.matches(listener.getConnection(), source);
    }
}
