package io.github.f000nkkk.livingrealms.platform.minecraft.network;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmUiState;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmUiStateCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Private S2C screen snapshot, registered in the play phase by each loader. */
public record RealmUiStatePayload(RealmUiState state) implements CustomPacketPayload {

    private static final String PATH = "realm_ui_state_v1";
    public static final Type<RealmUiStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    public static final StreamCodec<RegistryFriendlyByteBuf, RealmUiStatePayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(RealmUiStateCodec.encode(payload.state())),
            buffer -> new RealmUiStatePayload(
                    RealmUiStateCodec.decode(buffer.readByteArray(RealmUiStateCodec.MAX_BYTES))));

    @Override
    public Type<RealmUiStatePayload> type() {
        return TYPE;
    }
}
