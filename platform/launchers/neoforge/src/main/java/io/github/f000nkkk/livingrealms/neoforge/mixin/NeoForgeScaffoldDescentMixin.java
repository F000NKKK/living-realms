package io.github.f000nkkk.livingrealms.neoforge.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** NeoForge uses its own extensible scaffold predicate in the climbable motion path. */
@Mixin(LivingEntity.class)
abstract class NeoForgeScaffoldDescentMixin {
    @Redirect(method = "handleOnClimbable",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isScaffolding(Lnet/minecraft/world/entity/LivingEntity;)Z"),
            require = 1)
    private boolean livingrealms$scaffoldingDescent(BlockState state, LivingEntity entity) {
        return state.getBlock() instanceof RealmScaffolding || state.isScaffolding(entity);
    }
}
