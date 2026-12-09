package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Set;

import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Explicit conservative placement costs. Not a generic block-item conversion. */
final class MinecraftPlacementMaterials {

    private static final String VANILLA = "minecraft";
    private static final Set<String> SIMPLE_ROAD_BLOCKS = Set.of(
            "stone", "cobblestone", "mossy_cobblestone", "stone_bricks", "mossy_stone_bricks",
            "smooth_stone", "bricks", "andesite", "polished_andesite", "granite", "polished_granite",
            "diorite", "polished_diorite", "cobbled_deepslate", "deepslate_bricks",
            "polished_deepslate", "tuff", "polished_tuff", "tuff_bricks");

    private static final Set<String> ROAD_SLABS = Set.of(
            "stone_slab", "cobblestone_slab", "mossy_cobblestone_slab", "stone_brick_slab",
            "mossy_stone_brick_slab", "smooth_stone_slab", "brick_slab", "andesite_slab",
            "polished_andesite_slab", "granite_slab", "polished_granite_slab", "diorite_slab",
            "polished_diorite_slab", "cobbled_deepslate_slab", "deepslate_brick_slab",
            "polished_deepslate_slab", "tuff_slab", "polished_tuff_slab", "tuff_brick_slab");
    private static final String SLAB_TYPE = "type";
    private static final String WATERLOGGED = "waterlogged";

    private MinecraftPlacementMaterials() {}

    /** Registry identity and exact simple block/item implementations must agree. */
    static Option<PlacementMaterialDemand.Cost> resolve(SampleBlockState state) {
        requireNonNull(state);
        var desired = state.block();
        if (!VANILLA.equals(desired.namespace())) {
            return none();
        }
        boolean simple = SIMPLE_ROAD_BLOCKS.contains(desired.path());
        boolean slab = ROAD_SLABS.contains(desired.path());
        if (!simple && !slab) {
            return none();
        }
        int units = simple ? (state.properties().isEmpty() ? 1 : 0) : drySlabCost(state);
        if (units == 0) {
            return none();
        }
        var id = Identifier.fromNamespaceAndPath(desired.namespace(), desired.path());
        var block = BuiltInRegistries.BLOCK.getValue(id);
        // Defaulted registries may return a fallback; verify the exact ID.
        if (block == null || !id.equals(BuiltInRegistries.BLOCK.getKey(block))
                || (simple && (block.getClass() != Block.class || !block.defaultBlockState().getProperties().isEmpty()))
                || (slab && (block.getClass() != SlabBlock.class
                        || !block.defaultBlockState().getProperties().stream().map(property -> property.getName())
                                .collect(java.util.stream.Collectors.toUnmodifiableSet())
                                .equals(Set.of(SLAB_TYPE, WATERLOGGED))))) {
            return none();
        }
        var item = block.asItem();
        if (!(item instanceof BlockItem blockItem) || item.getClass() != BlockItem.class
                || blockItem.getBlock() != block) {
            return none();
        }
        var itemId = BuiltInRegistries.ITEM.getKey(item);
        if (!id.equals(itemId) || BuiltInRegistries.ITEM.getValue(itemId) != item) {
            return none();
        }
        return some(new PlacementMaterialDemand.Cost(new NamespacedId(itemId.getNamespace(), itemId.getPath()), units));
    }

    /** Dry exact slab states only: water and placement orientation are not supplied by this estimate. */
    private static int drySlabCost(SampleBlockState state) {
        var properties = state.properties();
        if (properties.size() != 2 || !"false".equals(properties.get(WATERLOGGED))) {
            return 0;
        }
        var type = properties.get(SLAB_TYPE);
        if (type == null) {
            return 0;
        }
        return switch (type) {
            case "bottom", "top" -> 1;
            case "double" -> 2;
            default -> 0;
        };
    }
}
