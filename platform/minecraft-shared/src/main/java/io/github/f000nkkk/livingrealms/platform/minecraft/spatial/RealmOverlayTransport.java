package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.server.level.ServerPlayer;

/** Optional loader-specific private S2C snapshot delivery. */
@FunctionalInterface
public interface RealmOverlayTransport {
    /** True means the client supports the geometry overlay; false means no overlay can be delivered. */
    boolean send(ServerPlayer player, ZoneOverlayFrame frame);
}
