package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

/**
 * Temporary full-cube support. Register only the block, not a BlockItem.
 * A later order-bound native adapter must own placement and cleanup.
 */
public final class ConstructionScaffold {
    public static final String PATH = "construction_scaffold";
    public static final ResourceKey<Block> KEY = ResourceKey.create(Registries.BLOCK,
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));

    private ConstructionScaffold() {}

    public static Block create() {
        return new Block(BlockBehaviour.Properties.of().setId(KEY)
                .strength(0.0F, 0.0F).noLootTable().pushReaction(PushReaction.IMMOVEABLE));
    }
}
