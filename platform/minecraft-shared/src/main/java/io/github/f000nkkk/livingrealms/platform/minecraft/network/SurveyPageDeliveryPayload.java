package io.github.f000nkkk.livingrealms.platform.minecraft.network;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDelivery;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDeliveryCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Optional, bounded play payload; loader registration fixes direction. */
public record SurveyPageDeliveryPayload(SurveyPageDelivery delivery) implements CustomPacketPayload {

    private static final String PATH = "realm_survey_delivery_v1";
    public static final Type<SurveyPageDeliveryPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, SurveyPageDeliveryPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(SurveyPageDeliveryCodec.encode(payload.delivery())
                    .unwrapOrElse(error -> { throw new IllegalArgumentException(error.name()); })),
            buffer -> new SurveyPageDeliveryPayload(SurveyPageDeliveryCodec.decode(buffer.readByteArray(SurveyPageDeliveryCodec.MAX_BYTES))
                    .unwrapOrElse(error -> { throw new IllegalArgumentException(error.name()); })));

    @Override
    public Type<SurveyPageDeliveryPayload> type() {
        return TYPE;
    }
}
