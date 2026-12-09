package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import java.util.function.Supplier;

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

/** Shared definitions for the two founding markers; no gameplay authority is implied by crafting. */
public final class FoundingBlocks {

    public static final Definition CAPITAL = new Definition("capital_block", () -> Blocks.STONE_BRICKS);
    public static final Definition SETTLEMENT = new Definition("settlement_block", () -> Blocks.DEEPSLATE_BRICKS);
    private static final float HARDNESS = 3.0F;
    private static final float RESISTANCE = 6.0F;

    private FoundingBlocks() {}

    public static final class Definition {
        private final String path;
        private final ResourceKey<Block> blockKey;
        private final ResourceKey<Item> itemKey;
        private final Supplier<Block> material;

        private Definition(String path, Supplier<Block> material) {
            this.path = path;
            this.material = material;
            var id = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, path);
            blockKey = ResourceKey.create(Registries.BLOCK, id);
            itemKey = ResourceKey.create(Registries.ITEM, id);
        }

        public String path() {
            return path;
        }

        public ResourceKey<Block> blockKey() {
            return blockKey;
        }

        public ResourceKey<Item> itemKey() {
            return itemKey;
        }

        public Block create() {
            return new Block(BlockBehaviour.Properties.ofFullCopy(material.get())
                    .setId(blockKey).strength(HARDNESS, RESISTANCE));
        }

        public Item item(Block block) {
            return new BlockItem(requireNonNull(block), new Item.Properties().setId(itemKey).useBlockDescriptionPrefix());
        }
    }
}
