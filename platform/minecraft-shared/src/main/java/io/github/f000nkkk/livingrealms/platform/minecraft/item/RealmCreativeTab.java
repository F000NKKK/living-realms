package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import static java.util.Objects.requireNonNull;

/** One shared tab definition; loader-specific code only registers the built tab. */
public final class RealmCreativeTab {
    public static final String PATH = "living_realms";
    public static final ResourceKey<CreativeModeTab> KEY = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));
    private static final String TITLE = "itemGroup.livingrealms.living_realms";

    private RealmCreativeTab() {}

    public static CreativeModeTab create(CreativeModeTab.Builder builder, Supplier<? extends Item> wand,
            Supplier<? extends Item> capital, Supplier<? extends Item> settlement) {
        requireNonNull(wand);
        requireNonNull(capital);
        requireNonNull(settlement);
        return requireNonNull(builder).title(Component.translatable(TITLE))
                .icon(() -> new ItemStack(wand.get()))
                .displayItems((parameters, output) -> {
                    output.accept(wand.get());
                    if (ExperimentalFeatures.enabled()) {
                        output.accept(capital.get());
                        output.accept(settlement.get());
                    }
                })
                .build();
    }
}
