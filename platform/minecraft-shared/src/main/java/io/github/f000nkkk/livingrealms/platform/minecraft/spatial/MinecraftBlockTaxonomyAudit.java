package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import com.google.gson.GsonBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/** Opt-in developer evidence, after server tag binding. Never used to authorize gameplay. */
final class MinecraftBlockTaxonomyAudit {

    static final String ENABLE_ENV = "LIVINGREALMS_BLOCK_TAXONOMY_AUDIT";
    static final String DIRECTORY = "livingrealms-block-taxonomy";
    private static final List<String> TAGS = List.of(
            "category/air",
            "category/plant",
            "category/wood",
            "category/stone",
            "category/soil",
            "category/fluid",
            "category/glass",
            "category/textile",
            "category/ceramic",
            "category/workstation",
            "category/storage",
            "category/mechanism",
            "category/architectural",
            "category/technical",
            "category/metal",
            "category/ice",
            "category/light",
            "category/organic",
            "category/mineral",
            "category/rail",
            "category/marker",
            "category/classified",
            "material/wood",
            "material/glass",
            "material/mineral",
            "material/ceramic",
            "material/metal",
            "material/textile",
            "material/soil",
            "material/ice",
            "material/organic",
            "processing/logs",
            "processing/stripped_logs",
            "processing/planks",
            "processing/slabs",
            "processing/stairs",
            "processing/walls",
            "processing/fences",
            "processing/fence_gates",
            "processing/doors",
            "processing/trapdoors",
            "processing/panes",
            "processing/raw_stone",
            "processing/polished",
            "processing/masonry",
            "hazard/damaging",
            "hazard/gravity",
            "construction/foundation",
            "construction/floor",
            "construction/wall",
            "construction/ceiling",
            "construction/roof",
            "construction/window",
            "construction/door",
            "construction/stairs",
            "construction/decoration");

    private MinecraftBlockTaxonomyAudit() {}

    static void export(Path worldRoot) throws IOException {
        var blocks = new TreeMap<String, Boolean>();
        var members = new TreeMap<String, List<String>>();
        var keys = new TreeMap<String, TagKey<Block>>();
        for (String path : TAGS) {
            var id = Identifier.fromNamespaceAndPath("livingrealms", path);
            keys.put(id.toString(), TagKey.create(Registries.BLOCK, id));
            members.put(id.toString(), new ArrayList<>());
        }
        // Query actual loaded tag membership, never infer from a name or translation.
        for (var block : BuiltInRegistries.BLOCK) {
            var name = BuiltInRegistries.BLOCK.getKey(block).toString();
            blocks.put(name, true);
            var state = block.defaultBlockState();
            for (var tag : keys.entrySet()) {
                if (state.is(tag.getValue())) {
                    members.get(tag.getKey()).add(name);
                }
            }
        }
        members.values().forEach(list -> list.sort(String::compareTo));
        var directory = worldRoot.resolve(DIRECTORY);
        Files.createDirectories(directory);
        var gson = new GsonBuilder().setPrettyPrinting().create();
        Files.writeString(directory.resolve("blocks.json"), gson.toJson(blocks));
        Files.writeString(directory.resolve("resolved-tags.json"), gson.toJson(members));
    }
}
