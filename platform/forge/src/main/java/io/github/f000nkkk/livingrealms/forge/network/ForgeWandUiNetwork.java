package io.github.f000nkkk.livingrealms.forge.network;

import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestHandler;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiRequestPayload;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiStatePayload;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkProtocol;

/** Independent optional play channel for private wand screen state. */
public final class ForgeWandUiNetwork {

    private static final String CHANNEL_PATH = "wand_ui_v10";
    private static final String REQUEST_CHANNEL_PATH = "wand_ui_requests_v9";
    private static final int PROTOCOL_VERSION = 1;

    private final Channel<CustomPacketPayload> channel;

    public ForgeWandUiNetwork(BiConsumer<WandUiDelivery, Connection> receiver) {
        channel = ChannelBuilder.named(Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, CHANNEL_PATH))
                .networkProtocolVersion(PROTOCOL_VERSION)
                .optional()
                .payloadChannel()
                .protocol(NetworkProtocol.PLAY)
                .clientbound()
                .addMain(WandUiStatePayload.TYPE, WandUiStatePayload.CODEC,
                        (payload, context) -> receiver.accept(payload.delivery(), context.getConnection()))
                .build();
    }

    /** Separate optional serverbound channel avoids a construction cycle with the state publisher. */
    public static Channel<CustomPacketPayload> registerRequests(WandUiRequestHandler<Connection> handler) {
        return ChannelBuilder.named(Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, REQUEST_CHANNEL_PATH))
                .networkProtocolVersion(PROTOCOL_VERSION)
                .optional()
                .payloadChannel()
                .protocol(NetworkProtocol.PLAY)
                .serverbound()
                .addMain(WandUiRequestPayload.TYPE, WandUiRequestPayload.CODEC, (packet, context) -> {
                    var player = context.getSender();
                    if (player != null) {
                        handler.accept(player, context.getConnection(), packet.request());
                    }
                })
                .build();
    }

    public boolean supports(ServerPlayer player) {
        return channel.isRemotePresent(player.connection.getConnection());
    }

    public void send(ServerPlayer player, WandUiDelivery state) {
        channel.send(new WandUiStatePayload(state), player.connection.getConnection());
    }
}
