package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftRealmZones;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

import static java.util.Objects.requireNonNull;

/** Shared definitions for the two founding markers; no gameplay authority is implied by crafting. */
public final class FoundingBlocks {

    public static final Definition CAPITAL = new Definition("capital_block", () -> Blocks.STONE_BRICKS);
    public static final Definition SETTLEMENT = new Definition("settlement_block", () -> Blocks.DEEPSLATE_BRICKS);
    private static final float HARDNESS = 3.0F;
    private static final float RESISTANCE = 6.0F;

    private FoundingBlocks() {}

    public static boolean holdingMarker(Player player) {
        return player.getMainHandItem().getItem() instanceof FoundingItem
                || player.getOffhandItem().getItem() instanceof FoundingItem;
    }

    public static boolean isMarkerKind(Block block, boolean capital) {
        return (capital ? CAPITAL : SETTLEMENT).id.equals(BuiltInRegistries.BLOCK.getKey(block));
    }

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

        public Block create(MinecraftRealmZones zones) {
            return new FoundingBlock(BlockBehaviour.Properties.ofFullCopy(material.get())
                    .setId(blockKey).strength(HARDNESS, RESISTANCE).pushReaction(PushReaction.IMMOVEABLE),
                    requireNonNull(zones), this == CAPITAL);
        }

        public Item item(Block block, MinecraftRealmZones zones) {
            var hint = "tooltip.livingrealms.founding.";
            var lore = new ItemLore(List.of(
                    Component.translatable(hint + path),
                    Component.translatable(hint + "preview", Component.keybind("key.use")),
                    Component.translatable(hint + "confirm", Component.keybind("key.sneak"),
                            Component.keybind("key.use"))));
            var properties = new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()
                    .component(DataComponents.LORE, lore);
            return new FoundingItem(requireNonNull(block), properties, requireNonNull(zones), this);
        }
    }

    /** Immovable anchor; only registered markers suppress vanilla explosion destruction. */
    private static final class FoundingBlock extends Block {
        private final MinecraftRealmZones zones;
        private final boolean capital;

        private FoundingBlock(Properties properties, MinecraftRealmZones zones, boolean capital) {
            super(properties);
            this.zones = zones;
            this.capital = capital;
        }

        /** Native interaction; only the server resolves ownership and settlement data. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos position, Player player,
                BlockHitResult hit) {
            if (player instanceof ServerPlayer serverPlayer && serverPlayer.getMainHandItem().isEmpty()
                    && serverPlayer.getOffhandItem().isEmpty()
                    && zones.inspectFoundingMarker(serverPlayer, level, position, capital)) {
                return InteractionResult.SUCCESS;
            }
            return super.useWithoutItem(state, level, position, player, hit);
        }

        @Override
        protected void onExplosionHit(BlockState state, ServerLevel level, BlockPos position, Explosion explosion,
                BiConsumer<ItemStack, BlockPos> onHit) {
            if (zones.allowFoundingBlockRemoval(level, position, state)) {
                super.onExplosionHit(state, level, position, explosion, onHit);
            }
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
            if (context.getLevel().isClientSide()) {
                // A click can reject or only preview. Let the server send both block and stack changes.
                return InteractionResult.SUCCESS_SERVER;
            }
            var position = context.getClickedPos().immutable();
            if (context.getPlayer() instanceof ServerPlayer player
                    && !zones.allowFoundingBlockPlacement(player, context.getLevel(), position,
                            context.getHand(), definition == CAPITAL)) {
                return InteractionResult.FAIL;
            }
            var result = super.place(context);
            if (context.getPlayer() instanceof ServerPlayer player) {
                zones.finishFoundingBlockItemPlacement(player, context.getLevel(), position, getBlock(),
                        context.getHand(), definition == CAPITAL, result.consumesAction());
                if (result instanceof InteractionResult.Success success
                        && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
                    // The client has not swung. Broadcast the confirmed swing back to the placer too.
                    return new InteractionResult.Success(InteractionResult.SwingSource.SERVER_ONLY,
                            success.itemContext());
                }
            }
            return result;
        }
    }
}
