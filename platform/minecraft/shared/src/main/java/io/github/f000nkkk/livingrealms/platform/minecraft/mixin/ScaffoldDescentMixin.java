package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla crouching descends on scaffolding, but stops descent on ordinary ladders. */
@Mixin(LivingEntity.class)
abstract class ScaffoldDescentMixin {
    @Redirect(method = "handleOnClimbable",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Ljava/lang/Object;)Z"),
            require = 1)
    private boolean livingrealms$scaffoldingDescent(BlockState state, Object expected) {
        return state.is((Block) expected) || (expected == Blocks.SCAFFOLDING && state.getBlock() instanceof RealmScaffolding);
    }
}
