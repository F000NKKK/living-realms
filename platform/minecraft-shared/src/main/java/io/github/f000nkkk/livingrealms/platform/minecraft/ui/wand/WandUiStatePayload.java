package io.github.f000nkkk.livingrealms.platform.minecraft.ui.wand;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiStateCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Private S2C screen snapshot, registered in the play phase by each loader. */
public record WandUiStatePayload(WandUiState state) implements CustomPacketPayload {

    private static final String PATH = "realm_ui_state_v1";
    public static final Type<WandUiStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, WandUiStatePayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(WandUiStateCodec.encode(payload.state())),
            buffer -> new WandUiStatePayload(
                    WandUiStateCodec.decode(buffer.readByteArray(WandUiStateCodec.MAX_BYTES))));

    @Override
    public Type<WandUiStatePayload> type() {
        return TYPE;
    }
}
