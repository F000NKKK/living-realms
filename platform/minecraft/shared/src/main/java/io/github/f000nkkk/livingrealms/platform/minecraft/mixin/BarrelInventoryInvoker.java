package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Publish one verified full inventory replacement, not separate debit and credit writes. */
@Mixin(BarrelBlockEntity.class)
public interface BarrelInventoryInvoker {
    @Invoker("setItems")
    void livingRealms$replaceItems(NonNullList<ItemStack> items);
}
