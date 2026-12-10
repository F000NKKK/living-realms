package io.github.f000nkkk.livingrealms.platform.minecraft.network;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayCodec;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlayFrame;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Shared typed S2C wrapper around the loader-independent bounded protocol. */
public record RealmOverlayPayload(ZoneOverlayFrame frame) implements CustomPacketPayload {

    public static final Type<RealmOverlayPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, "zone_overlay_v4"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RealmOverlayPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeByteArray(ZoneOverlayCodec.encode(payload.frame())),
            buffer -> new RealmOverlayPayload(ZoneOverlayCodec.decode(buffer.readByteArray(ZoneOverlayCodec.MAX_BYTES))));

    @Override
    public Type<RealmOverlayPayload> type() {
        return TYPE;
    }
}
