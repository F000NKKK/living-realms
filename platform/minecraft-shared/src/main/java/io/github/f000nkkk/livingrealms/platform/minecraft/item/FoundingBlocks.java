package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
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

    public static boolean isMarker(Block block) {
        var id = BuiltInRegistries.BLOCK.getKey(block);
        return CAPITAL.id.equals(id) || SETTLEMENT.id.equals(id);
    }

    public static final class Definition {
        private final String path;
        private final Identifier id;
        private final ResourceKey<Block> blockKey;
        private final ResourceKey<Item> itemKey;
        private final Supplier<Block> material;

        private Definition(String path, Supplier<Block> material) {
            this.path = path;
            this.material = material;
            id = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, path);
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

        public Item item(Block block, MinecraftRealmZones zones) {
            return new FoundingItem(requireNonNull(block),
                    new Item.Properties().setId(itemKey).useBlockDescriptionPrefix(), requireNonNull(zones), this);
        }
    }

    /** Vanilla placement first; the server checks the resulting block before founding. */
    private static final class FoundingItem extends BlockItem {
        private final MinecraftRealmZones zones;
        private final Definition definition;

        private FoundingItem(Block block, Item.Properties properties, MinecraftRealmZones zones, Definition definition) {
            super(block, properties);
            this.zones = zones;
            this.definition = definition;
        }

        @Override
        public InteractionResult place(BlockPlaceContext context) {
            var position = context.getClickedPos().immutable();
            var result = super.place(context);
            if (result.consumesAction() && context.getPlayer() instanceof ServerPlayer player) {
                zones.queueFoundingPlacement(player, context.getLevel(), position, getBlock(), definition == CAPITAL);
            }
            return result;
        }
    }
}
