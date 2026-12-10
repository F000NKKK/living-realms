package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.spatial.AnvilChunkPayload;
import io.github.f000nkkk.livingrealms.platform.spatial.AnvilSectionPalette;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import static java.util.Objects.requireNonNull;

/**
 * Cold diagnostic decoder of the pinned 26.3 chunk layout. A trusted host
 * supplies the authenticated dimension's quiescent region directory and exact
 * current data version. No registry mutation, world access, data fixing or
 * save acknowledgement. Unsupported or incomplete observations are refused.
 */
final class MinecraftSavedShelterObservation {
    private static final int SIDE = 16;
    private static final int BARREL_SLOTS = 27;
    private static final long NBT_QUOTA = 32L * 1024 * 1024;
    private static final String BARREL = "minecraft:barrel";

    private MinecraftSavedShelterObservation() {}

    static ShelterPlacementIntent.Observation read(Path regionDirectory, int dataVersion,
            ShelterPlacementIntent intent) throws IOException {
        requireNonNull(intent);
        if (intent.slot() >= BARREL_SLOTS) {
            throw new IOException("Not an ordinary barrel slot");
        }
        var target = readChunk(regionDirectory, dataVersion, intent.target());
        var source = sameChunk(intent.target(), intent.source())
                ? target : readChunk(regionDirectory, dataVersion, intent.source());
        var selected = paletteEntry(target, intent.target());
        // Placement intents only cover stateless blocks. A compact identifier
        // encodes the default state; trusted plan admission separately excludes
        // blocks with properties. Refuse explicit property maps at this target.
        if (!(selected instanceof StringTag string)) {
            throw new IOException("Persisted target is not a stateless block");
        }
        var block = matchingBlock(string.value(), intent);
        if (blockEntity(target, intent.target()) != null) {
            throw new IOException("Unexpected block entity at placement target");
        }
        var sourceState = paletteEntry(source, intent.source());
        if (!isBarrelState(sourceState)) {
            throw new IOException("Persisted source is not an ordinary barrel state");
        }
        var barrel = blockEntity(source, intent.source());
        if (barrel == null || !matchesId(barrel.getStringOr("id", ""), BARREL)
                || barrel.contains("lock") || barrel.contains("Lock")
                || barrel.contains("LootTable") || barrel.contains("loot_table")
                || barrel.contains("components") || packed(barrel)) {
            throw new IOException("Persisted source is not an unlocked materialized barrel");
        }
        return new ShelterPlacementIntent.Observation(block, intent.item(), slotCount(barrel, intent));
    }

    private static boolean isBarrelState(Tag state) {
        if (state instanceof StringTag string) {
            return matchesId(string.value(), BARREL);
        }
        return state instanceof CompoundTag compound
                && matchesId(compound.getStringOr("id", ""), BARREL)
                && compound.getCompound("properties").isPresent();
    }

    private static boolean packed(CompoundTag barrel) {
        return barrel.contains("keepPacked")
                && (!(barrel.get("keepPacked") instanceof ByteTag) || barrel.getBooleanOr("keepPacked", false));
    }

    private static boolean sameChunk(BlockPoint a, BlockPoint b) {
        return Math.floorDiv(a.x(), SIDE) == Math.floorDiv(b.x(), SIDE)
                && Math.floorDiv(a.z(), SIDE) == Math.floorDiv(b.z(), SIDE);
    }

    private static CompoundTag readChunk(Path directory, int dataVersion, BlockPoint point) throws IOException {
        int x = Math.floorDiv(point.x(), SIDE);
        int z = Math.floorDiv(point.z(), SIDE);
        byte[] payload = AnvilChunkPayload.read(directory, x, z);
        try (var input = new DataInputStream(new ByteArrayInputStream(payload))) {
            var root = NbtIo.read(input, NbtAccounter.create(NBT_QUOTA));
            if (input.read() != -1 || exactInt(root, "DataVersion") != dataVersion
                    || exactInt(root, "xPos") != x || exactInt(root, "zPos") != z
                    || !matchesId(root.getStringOr("Status", ""), "minecraft:full")) {
                throw new IOException("Unexpected persisted chunk identity, version or status");
            }
            return root;
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode saved chunk NBT", failure);
        }
    }

    private static Tag paletteEntry(CompoundTag root, BlockPoint point) throws IOException {
        var sections = list(root, "sections");
        CompoundTag selected = null;
        int y = Math.floorDiv(point.y(), SIDE);
        for (int i = 0; i < sections.size(); i++) {
            var section = compound(sections, i);
            var coordinate = section.get("Y");
            if (!(coordinate instanceof ByteTag) && !(coordinate instanceof IntTag)) {
                throw new IOException("Invalid persisted section coordinate");
            }
            if (section.getIntOr("Y", Integer.MIN_VALUE) == y) {
                if (selected != null) throw new IOException("Duplicate persisted section");
                selected = section;
            }
        }
        if (selected == null) throw new IOException("Missing persisted section");
        var states = selected.getCompound("block_states")
                .orElseThrow(() -> new IOException("Missing persisted block states"));
        var palette = list(states, "palette");
        long[] data = states.contains("data") ? states.getLongArray("data")
                .orElseThrow(() -> new IOException("Invalid packed section data")) : new long[0];
        return palette.get(AnvilSectionPalette.indexAt(palette.size(), data, point));
    }

    private static CompoundTag blockEntity(CompoundTag root, BlockPoint point) throws IOException {
        var entities = list(root, "block_entities");
        CompoundTag found = null;
        for (int i = 0; i < entities.size(); i++) {
            var row = compound(entities, i);
            if (exactInt(row, "x") == point.x() && exactInt(row, "y") == point.y()
                    && exactInt(row, "z") == point.z()) {
                if (found != null) throw new IOException("Duplicate persisted block entity");
                found = row;
            }
        }
        return found;
    }

    private static int slotCount(CompoundTag barrel, ShelterPlacementIntent intent) throws IOException {
        var items = list(barrel, "Items");
        boolean[] seen = new boolean[BARREL_SLOTS];
        int count = 0;
        for (int i = 0; i < items.size(); i++) {
            var stack = compound(items, i);
            if (!(stack.get("Slot") instanceof ByteTag)) throw new IOException("Invalid persisted item slot");
            int slot = Byte.toUnsignedInt(stack.getByteOr("Slot", (byte) -1));
            if (slot >= BARREL_SLOTS || seen[slot]) throw new IOException("Duplicate or invalid persisted item slot");
            seen[slot] = true;
            if (slot == intent.slot()) {
                if (!matchesId(stack.getStringOr("id", ""), intent.item().toString())
                        || stack.contains("components")) {
                    throw new IOException("Unexpected persisted item identity or components");
                }
                // The modern item codec defaults an omitted count to one.
                count = stack.contains("count") ? exactInt(stack, "count") : 1;
                if (count <= 0) throw new IOException("Invalid persisted stack count");
            }
        }
        return count;
    }

    private static NamespacedId matchingBlock(String raw, ShelterPlacementIntent intent) throws IOException {
        if (matchesId(raw, intent.beforeBlock().toString())) return intent.beforeBlock();
        if (matchesId(raw, intent.desiredBlock().toString())) return intent.desiredBlock();
        throw new IOException("Unexpected persisted target block");
    }

    private static boolean matchesId(String raw, String canonical) {
        return canonical.equals(raw) || (canonical.startsWith("minecraft:") && canonical.substring(10).equals(raw));
    }

    private static int exactInt(CompoundTag tag, String name) throws IOException {
        if (!(tag.get(name) instanceof IntTag)) throw new IOException("Missing or invalid integer: " + name);
        return tag.getIntOr(name, 0);
    }

    private static ListTag list(CompoundTag tag, String name) throws IOException {
        return tag.getList(name).orElseThrow(() -> new IOException("Missing or invalid list: " + name));
    }

    private static CompoundTag compound(ListTag list, int index) throws IOException {
        return list.getCompound(index).orElseThrow(() -> new IOException("Invalid list compound"));
    }
}
