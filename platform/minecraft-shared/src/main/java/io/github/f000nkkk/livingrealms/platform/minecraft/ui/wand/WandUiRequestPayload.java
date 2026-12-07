package io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiRequestCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Shared C2S play payload; registration must restrict delivery to the server. */
public record WandUiRequestPayload(UiRequest<WandUiAction> request) implements CustomPacketPayload {

    private static final String PATH = "realm_ui_request_v7";
    public static final Type<WandUiRequestPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, WandUiRequestPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(WandUiRequestCodec.encode(payload.request())),
            buffer -> new WandUiRequestPayload(
                    WandUiRequestCodec.decode(buffer.readByteArray(WandUiRequestCodec.MAX_BYTES))));

    @Override
    public Type<WandUiRequestPayload> type() {
        return TYPE;
    }
}
