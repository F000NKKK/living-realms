package io.github.f000nkkk.livingrealms.platform.minecraft.network;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyExchange;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyExchangeCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Optional, bounded play payload; loader registration fixes direction. */
public record SurveyPageRequestPayload(SurveyExchange.Request request) implements CustomPacketPayload {

    private static final String PATH = "realm_survey_request_v2";
    public static final Type<SurveyPageRequestPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, SurveyPageRequestPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(SurveyExchangeCodec.encodeRequest(payload.request())
                    .unwrapOrElse(error -> { throw new IllegalArgumentException(error.name()); })),
            buffer -> new SurveyPageRequestPayload(SurveyExchangeCodec.decodeRequest(buffer.readByteArray(SurveyExchangeCodec.MAX_REQUEST_BYTES))
                    .unwrapOrElse(error -> { throw new IllegalArgumentException(error.name()); })));

    @Override
    public Type<SurveyPageRequestPayload> type() {
        return TYPE;
    }
}
