package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;

import static java.util.Objects.requireNonNull;

/** Shared content identity and factory; founding is not enabled until its server contract exists. */
public final class CapitalBlock {

    public static final String PATH = "capital_block";
    public static final Identifier ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH);
    public static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);
    public static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, ID);
    private static final float HARDNESS = 3.0F;
    private static final float RESISTANCE = 6.0F;

    private CapitalBlock() {}

    public static Block create() {
        return new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.STONE_BRICKS)
                .setId(BLOCK_KEY).strength(HARDNESS, RESISTANCE));
    }

    public static Item item(Block block) {
        return new BlockItem(requireNonNull(block), new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix());
    }
}
