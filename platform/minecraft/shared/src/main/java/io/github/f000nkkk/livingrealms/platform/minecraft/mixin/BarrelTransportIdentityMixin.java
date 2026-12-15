package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import java.util.Optional;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.TransportStockIdentity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Store the identity with the original vanilla barrel, without touching item slots. */
@Mixin(BarrelBlockEntity.class)
abstract class BarrelTransportIdentityMixin implements TransportStockIdentity {
    @Unique private static final String livingRealms$STAMP = "livingrealms_transport_stock";
    @Unique private Stamp livingRealms$stamp;

    @Override public Optional<Stamp> livingRealms$transportStamp() {
        return Optional.ofNullable(livingRealms$stamp);
    }

    @Override public boolean livingRealms$bindTransportStamp(Stamp stamp) {
        var barrel = (BarrelBlockEntity) (Object) this;
        if (livingRealms$stamp != null || stamp == null || !stamp.at(barrel.getBlockPos())
                || barrel.isRemoved() || !(barrel.getLevel() instanceof net.minecraft.server.level.ServerLevel level)
                || !level.getServer().isSameThread()
                || !stamp.matches(barrel.getBlockPos(), level.dimension().identifier().toString())) return false;
        livingRealms$stamp = stamp;
        return true;
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void livingRealms$saveTransportStamp(ValueOutput out, CallbackInfo ci) {
        out.storeNullable(livingRealms$STAMP, Stamp.CODEC, livingRealms$stamp);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void livingRealms$loadTransportStamp(ValueInput in, CallbackInfo ci) {
        var barrel = (BarrelBlockEntity) (Object) this;
        livingRealms$stamp = in.read(livingRealms$STAMP, Stamp.CODEC)
                .filter(stamp -> stamp.at(barrel.getBlockPos())).orElse(null);
    }
}
