package io.github.f000nkkk.livingrealms.forge.network;

import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageRequestPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.network.SurveyPageDeliveryPayload;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.SurveyPageRequestHandler;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDelivery;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkProtocol;

/** Separate optional direction-specific channels, independent of legacy wand UI channels. */
public final class ForgeSurveyNetwork {

    private static final String DELIVERY_PATH = "survey_delivery_v1";
    private static final String REQUEST_PATH = "survey_requests_v1";
    private static final int VERSION = 1;

    private final Channel<CustomPacketPayload> delivery;

    public ForgeSurveyNetwork(BiConsumer<SurveyPageDelivery, Connection> receiver) {
        delivery = ChannelBuilder.named(Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, DELIVERY_PATH))
                .networkProtocolVersion(VERSION).optional().payloadChannel().protocol(NetworkProtocol.PLAY)
                .clientbound().addMain(SurveyPageDeliveryPayload.TYPE, SurveyPageDeliveryPayload.CODEC,
                        (packet, context) -> receiver.accept(packet.delivery(), context.getConnection()))
                .build();
    }

    public static Channel<CustomPacketPayload> registerRequests(SurveyPageRequestHandler<Connection> handler) {
        return ChannelBuilder.named(Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, REQUEST_PATH))
                .networkProtocolVersion(VERSION).optional().payloadChannel().protocol(NetworkProtocol.PLAY)
                .serverbound().addMain(SurveyPageRequestPayload.TYPE, SurveyPageRequestPayload.CODEC,
                        (packet, context) -> {
                            var player = context.getSender();
                            if (player != null) {
                                handler.accept(player, context.getConnection(), packet.request());
                            }
                        }).build();
    }

    public void send(ServerPlayer player, SurveyPageDelivery page) {
        var connection = player.connection.getConnection();
        if (delivery.isRemotePresent(connection)) {
            delivery.send(new SurveyPageDeliveryPayload(page), connection);
        }
    }
}
