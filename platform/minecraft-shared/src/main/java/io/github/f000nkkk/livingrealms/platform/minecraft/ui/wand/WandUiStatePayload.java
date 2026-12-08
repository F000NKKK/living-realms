package io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDeliveryCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Private S2C screen snapshot, registered in the play phase by each loader. */
public record WandUiStatePayload(WandUiDelivery delivery) implements CustomPacketPayload {

    private static final String PATH = "realm_ui_state_v11";
    public static final Type<WandUiStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, WandUiStatePayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(WandUiDeliveryCodec.encode(payload.delivery())),
            buffer -> new WandUiStatePayload(
                    WandUiDeliveryCodec.decode(buffer.readByteArray(WandUiDeliveryCodec.MAX_BYTES))));

    @Override
    public Type<WandUiStatePayload> type() {
        return TYPE;
    }
}
