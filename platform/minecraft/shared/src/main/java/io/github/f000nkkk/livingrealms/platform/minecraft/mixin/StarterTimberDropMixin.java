package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.entity.StarterTimberDrop;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep only the exact live batch's ground entities distinct. */
@Mixin(ItemEntity.class)
abstract class StarterTimberDropMixin implements StarterTimberDrop {
    @Unique
    private boolean livingRealms$held;

    @Override
    public void livingRealms$hold(boolean held) {
        livingRealms$held = held;
    }

    @Override
    public boolean livingRealms$isHeld() {
        return livingRealms$held;
    }

    @Inject(method = "isMergable", at = @At("HEAD"), cancellable = true)
    private void livingRealms$separateClaimedTimber(CallbackInfoReturnable<Boolean> result) {
        if (livingRealms$held) result.setReturnValue(false);
    }
}
