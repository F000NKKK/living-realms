package io.github.f000nkkk.livingrealms.platform.minecraft.network;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmUiAction;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmUiRequestCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Shared C2S play payload; registration must restrict delivery to the server. */
public record RealmUiRequestPayload(UiRequest<RealmUiAction> request) implements CustomPacketPayload {

    private static final String PATH = "realm_ui_request_v1";
    public static final Type<RealmUiRequestPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, RealmUiRequestPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(RealmUiRequestCodec.encode(payload.request())),
            buffer -> new RealmUiRequestPayload(
                    RealmUiRequestCodec.decode(buffer.readByteArray(RealmUiRequestCodec.MAX_BYTES))));

    @Override
    public Type<RealmUiRequestPayload> type() {
        return TYPE;
    }
}
