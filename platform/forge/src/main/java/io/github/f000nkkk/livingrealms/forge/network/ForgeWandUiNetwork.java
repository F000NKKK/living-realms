package io.github.f000nkkk.livingrealms.forge.network;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand.WandUiStatePayload;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkProtocol;

/** Independent optional play channel for private wand screen state. */
public final class ForgeWandUiNetwork {

    private static final String CHANNEL_PATH = "wand_ui";
    private static final int PROTOCOL_VERSION = 1;

    private final Channel<CustomPacketPayload> channel;

    public ForgeWandUiNetwork(BiConsumer<WandUiState, Connection> receiver) {
        channel = ChannelBuilder.named(Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, CHANNEL_PATH))
                .networkProtocolVersion(PROTOCOL_VERSION)
                .optional()
                .payloadChannel()
                .protocol(NetworkProtocol.PLAY)
                .clientbound()
                .addMain(WandUiStatePayload.TYPE, WandUiStatePayload.CODEC,
                        (payload, context) -> receiver.accept(payload.state(), context.getConnection()))
                .build();
    }

    public boolean supports(ServerPlayer player) {
        return channel.isRemotePresent(player.connection.getConnection());
    }

    public void send(ServerPlayer player, WandUiState state) {
        channel.send(new WandUiStatePayload(state), player.connection.getConnection());
    }
}
