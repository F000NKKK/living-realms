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

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Conservative first-slice capability. Not a generic block-item conversion. */
final class MinecraftPlacementMaterials {

    private static final String VANILLA = "minecraft";
    private static final Set<String> SIMPLE_ROAD_BLOCKS = Set.of(
            "stone", "cobblestone", "mossy_cobblestone", "stone_bricks", "mossy_stone_bricks",
            "smooth_stone", "bricks", "andesite", "polished_andesite", "granite", "polished_granite",
            "diorite", "polished_diorite", "cobbled_deepslate", "deepslate_bricks",
            "polished_deepslate", "tuff", "polished_tuff", "tuff_bricks");

    private MinecraftPlacementMaterials() {}

    /** Registry identity and exact simple block/item implementations must agree. */
    static Option<PlacementMaterialDemand.Cost> resolve(SampleBlockState state) {
        requireNonNull(state);
        var desired = state.block();
        if (!VANILLA.equals(desired.namespace()) || !SIMPLE_ROAD_BLOCKS.contains(desired.path())
                || !state.properties().isEmpty()) {
            return none();
        }
        var id = Identifier.fromNamespaceAndPath(desired.namespace(), desired.path());
        var block = BuiltInRegistries.BLOCK.getValue(id);
        // Defaulted registries may return a fallback; verify the exact ID.
        if (block == null || !id.equals(BuiltInRegistries.BLOCK.getKey(block))
                || block.getClass() != Block.class || !block.defaultBlockState().getProperties().isEmpty()) {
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
        return some(new PlacementMaterialDemand.Cost(new NamespacedId(itemId.getNamespace(), itemId.getPath()), 1));
    }
}
