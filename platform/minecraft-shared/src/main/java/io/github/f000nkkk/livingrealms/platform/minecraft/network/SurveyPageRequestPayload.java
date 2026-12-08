package io.github.f000nkkk.livingrealms.platform.minecraft.network;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequest;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequestCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Optional, bounded play payload; loader registration fixes direction. */
public record SurveyPageRequestPayload(SurveyPageRequest request) implements CustomPacketPayload {

    private static final String PATH = "realm_survey_request_v1";
    public static final Type<SurveyPageRequestPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, SurveyPageRequestPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(SurveyPageRequestCodec.encode(payload.request())
                    .unwrapOrElse(error -> { throw new IllegalArgumentException(error.name()); })),
            buffer -> new SurveyPageRequestPayload(SurveyPageRequestCodec.decode(buffer.readByteArray(SurveyPageRequestCodec.MAX_BYTES))
                    .unwrapOrElse(error -> { throw new IllegalArgumentException(error.name()); })));

    @Override
    public Type<SurveyPageRequestPayload> type() {
        return TYPE;
    }
}
