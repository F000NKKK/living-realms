package io.github.f000nkkk.livingrealms.forge.network;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.RealmOverlayPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmOverlayTransport;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkProtocol;

/** Forge play-phase, clientbound-only adapter for the common overlay protocol. */
public final class ForgeOverlayNetwork implements RealmOverlayTransport {

    private static final String CHANNEL_PATH = "zone_overlay";
    private static final int PROTOCOL_VERSION = 1;

    private final Channel<CustomPacketPayload> channel;

    public ForgeOverlayNetwork(BiConsumer<ZoneOverlayFrame, Connection> receiver) {
        channel = ChannelBuilder.named(Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, CHANNEL_PATH))
                .networkProtocolVersion(PROTOCOL_VERSION)
                .optional()
                .payloadChannel()
                .protocol(NetworkProtocol.PLAY)
                .clientbound()
                .addMain(RealmOverlayPayload.TYPE, RealmOverlayPayload.CODEC,
                        (payload, context) -> receiver.accept(payload.frame(), context.getConnection()))
                .build();
    }

    @Override
    public boolean send(ServerPlayer player, ZoneOverlayFrame frame) {
        var connection = player.connection.getConnection();
        if (!channel.isRemotePresent(connection)) {
            return false;
        }
        channel.send(new RealmOverlayPayload(frame), connection);
        return true;
    }
}
