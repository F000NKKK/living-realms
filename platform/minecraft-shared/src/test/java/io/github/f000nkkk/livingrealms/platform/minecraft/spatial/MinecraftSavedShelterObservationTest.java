package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftSavedShelterObservationTest {
    private static final int VERSION = 5023;
    private static final int SECTOR = 4096;
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final NamespacedId AIR = new NamespacedId("minecraft", "air");
    @TempDir Path directory;

    private static ShelterPlacementIntent intent(BlockPoint source, int before, int cost) {
        return new ShelterPlacementIntent(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                new Revision(1), 0, WORLD, new BlockPoint(-16, 64, 0), AIR, STONE,
                source, 3, STONE, before, cost);
    }

    private static CompoundTag barrelState() {
        var state = new CompoundTag();
        state.putString("id", "minecraft:barrel");
        var properties = new CompoundTag();
        properties.putString("facing", "north");
        properties.putString("open", "false");
        state.put("properties", properties);
        return state;
    }

    private static CompoundTag stack(int slot, int count) {
        var stack = new CompoundTag();
        stack.putByte("Slot", (byte) slot);
        stack.putString("id", "minecraft:stone");
        if (count != 1) stack.putInt("count", count);
        return stack;
    }

    private static CompoundTag barrel(BlockPoint source, ListTag items) {
        var row = new CompoundTag();
        row.putString("id", "minecraft:barrel");
        row.putInt("x", source.x());
        row.putInt("y", source.y());
        row.putInt("z", source.z());
        row.put("Items", items);
        return row;
    }

    private static ListTag list(Tag... rows) {
        var list = new ListTag();
        for (var row : rows) list.add(row);
        return list;
    }

    private static CompoundTag chunk(int x, int z, Tag first, Tag second, ListTag entities) {
        var root = new CompoundTag();
        root.putInt("DataVersion", VERSION);
        root.putInt("xPos", x);
        root.putInt("zPos", z);
        root.putString("Status", "minecraft:full");
        var section = new CompoundTag();
        section.putByte("Y", (byte) 4);
        var states = new CompoundTag();
        if (second == null) {
            states.put("palette", list(first));
        } else {
            states.put("palette", list(first, second));
            long[] data = new long[256];
            data[0] = 1L << 4; // local (1,0,0) selects the second palette entry
            states.putLongArray("data", data);
        }
        section.put("block_states", states);
        root.put("sections", list(section));
        root.put("block_entities", entities);
        return root;
    }

    /** Serialize with the actual loader's NBT implementation, not a hand-built NBT encoder. */
    private Path write(int x, int z, CompoundTag root) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            NbtIo.write(root, out);
        }
        byte[] payload = buffer.toByteArray();
        int sectors = (payload.length + 5 + SECTOR - 1) / SECTOR;
        var region = ByteBuffer.allocate((sectors + 2) * SECTOR);
        int entry = Math.floorMod(x, 32) + 32 * Math.floorMod(z, 32);
        region.putInt(entry * Integer.BYTES, (2 << 8) | sectors);
        region.position(2 * SECTOR);
        region.putInt(payload.length + 1).put((byte) 3).put(payload);
        return Files.write(directory.resolve("r." + Math.floorDiv(x, 32) + "."
                + Math.floorDiv(z, 32) + ".mca"), region.array());
    }

    @Test
    void realServerSavedWorld() throws IOException {
        var world = System.getProperty("livingrealms.smoke.shelterWorld");
        org.junit.jupiter.api.Assumptions.assumeTrue(world != null, "Explicit isolated server fixture required");
        var expected = ShelterPlacementIntent.Recovery.valueOf(
                System.getProperty("livingrealms.smoke.shelterExpected"));
        assertTrue(expected == ShelterPlacementIntent.Recovery.UNCHANGED
                || expected == ShelterPlacementIntent.Recovery.APPLIED);
        var root = Path.of(world);
        // level.dat is gzip-compressed NBT; use the actual saved world's version.
        int version;
        try (var input = new DataInputStream(new java.util.zip.GZIPInputStream(
                Files.newInputStream(root.resolve("level.dat"))))) {
            var level = NbtIo.read(input, net.minecraft.nbt.NbtAccounter.create(32L * 1024 * 1024));
            var data = level.getCompound("Data").orElseThrow(() -> new IOException("Missing level data"));
            version = data.getInt("DataVersion").orElseThrow(() -> new IOException("Missing level data version"));
        }
        var intent = new ShelterPlacementIntent(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                new Revision(1), 0, WORLD, new BlockPoint(15, 100, 0), AIR, STONE,
                new BlockPoint(16, 100, 0), 3, STONE, 32, 2);
        // 26.3 may relocate the overworld dimension directory. Do not select
        // an arbitrary matching region elsewhere in the world.
        var modern = root.resolve("dimensions/minecraft/overworld/region");
        var legacy = root.resolve("region");
        if (Files.isDirectory(modern) == Files.isDirectory(legacy)) {
            throw new IOException("Missing or ambiguous overworld region directory");
        }
        var observed = MinecraftSavedShelterObservation.read(
                Files.isDirectory(modern) ? modern : legacy, version, intent);
        var expectedObservation = expected == ShelterPlacementIntent.Recovery.UNCHANGED
                ? new ShelterPlacementIntent.Observation(AIR, STONE, 32)
                : new ShelterPlacementIntent.Observation(STONE, STONE, 30);
        assertEquals(expectedObservation, observed);
        assertEquals(expected, intent.classify(some(observed)));
    }

    @Test
    void persistedPrefixChecksExactSolidsClearanceAndBlockEntities() throws IOException {
        var point = new BlockPoint(-16, 64, 0);
        var next = new BlockPoint(-15, 64, 0);
        var stone = new MaterializedShelter.Cell(point, ShelterPlan.Role.FLOOR, some(STONE));
        var clear = new MaterializedShelter.Cell(next, ShelterPlan.Role.CLEARANCE, none());
        var wrong = new MaterializedShelter.Cell(point, ShelterPlan.Role.FLOOR,
                some(new NamespacedId("minecraft", "dirt")));
        var reader = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD);
        var match = ShelterPlacementJournal.PrefixObservation.MATCH;
        var conflict = ShelterPlacementJournal.PrefixObservation.CONFLICT;
        var unavailable = ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
        assertEquals(unavailable, reader.prefix(WORLD, stone));
        assertEquals(unavailable, reader.prefix(new NamespacedId("minecraft", "the_nether"), stone));
        for (String air : new String[]{"air", "minecraft:cave_air", "void_air", "water"}) {
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), StringTag.valueOf(air), list()));
            reader = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD);
            assertEquals(match, reader.prefix(WORLD, stone));
            assertEquals(conflict, reader.prefix(WORLD, wrong));
            assertEquals(air.equals("air") || air.equals("minecraft:cave_air") ? match : conflict,
                    reader.prefix(WORLD, clear));
        }
        write(-1, 0, chunk(-1, 0, barrelState(), null, list()));
        assertEquals(conflict, new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD)
                .prefix(WORLD, stone));
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list(barrel(point, list()))));
        assertEquals(conflict, new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD)
                .prefix(WORLD, stone));
    }

    @Test
    void boundColdReaderRejectsForeignPendingAndCanReadAfterFailedChunkLookup() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        var reader = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD);
        assertThrows(IOException.class, () -> reader.pending(intent));
        var path = write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(),
                list(barrel(intent.source(), list(stack(3, 30))))));
        var bytes = Files.readAllBytes(path);
        assertEquals(some(new ShelterPlacementIntent.Observation(STONE, STONE, 30)), reader.pending(intent));
        var wrongDimension = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION,
                new NamespacedId("minecraft", "the_nether"));
        assertThrows(IOException.class, () -> wrongDimension.pending(intent));
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }

    @Test
    void mixedPaletteRoundTripAndDefaultBarrelState() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        for (var source : new Tag[]{barrelState(), StringTag.valueOf("barrel")}) {
            var root = chunk(-1, 0, StringTag.valueOf("minecraft:stone"), source,
                    list(barrel(intent.source(), list(stack(3, 30), stack(7, 4)))));
            var path = write(-1, 0, root);
            var original = Files.readAllBytes(path);
            var observed = MinecraftSavedShelterObservation.read(directory, VERSION, intent);
            assertEquals(new ShelterPlacementIntent.Observation(STONE, STONE, 30), observed);
            assertEquals(ShelterPlacementIntent.Recovery.APPLIED, intent.classify(some(observed)));
            assertArrayEquals(original, Files.readAllBytes(path));
        }
    }

    @Test
    void distinctRegionsAndExhaustedOrDefaultCountSlot() throws IOException {
        var intent = intent(new BlockPoint(512, 64, 0), 1, 1);
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list()));
        var source = chunk(32, 0, StringTag.valueOf("minecraft:barrel"), null,
                list(barrel(intent.source(), list(stack(5, 2)))));
        write(32, 0, source);
        var empty = MinecraftSavedShelterObservation.read(directory, VERSION, intent);
        assertEquals(0, empty.count());
        assertEquals(ShelterPlacementIntent.Recovery.APPLIED, intent.classify(some(empty)));
        var defaultCount = barrel(intent.source(), list(stack(3, 1)));
        var defaultChunk = chunk(32, 0, StringTag.valueOf("barrel"), null, list(defaultCount));
        write(32, 0, defaultChunk);
        var one = MinecraftSavedShelterObservation.read(directory, VERSION, intent);
        assertEquals(1, one.count());
        assertEquals(ShelterPlacementIntent.Recovery.BLOCK_ONLY, intent.classify(some(one)));
    }

    @Test
    void rejectsWrongVersionCoordinatesAndUnexpectedTargetProperties() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        var entities = list(barrel(intent.source(), list(stack(3, 30))));
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(), entities));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION - 1, intent));
        write(-1, 0, chunk(0, 0, StringTag.valueOf("stone"), barrelState(), entities));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
        write(-1, 0, chunk(-1, 0, barrelState(), barrelState(), entities));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
    }

    @Test
    void rejectsLockedPackedDuplicateAndNonordinaryInventoryEvidence() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        for (String key : new String[]{"lock", "Lock", "LootTable", "loot_table", "components", "keepPacked"}) {
            var row = barrel(intent.source(), list(stack(3, 30)));
            row.putString(key, "fixture");
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(), list(row)));
            assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent), key);
        }
        var modified = stack(3, 30);
        modified.put("components", new CompoundTag());
        for (var items : new ListTag[]{list(stack(3, 30), stack(3, 30)), list(stack(27, 1)),
                list(stack(3, 0)), list(modified)}) {
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(),
                    list(barrel(intent.source(), items))));
            assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
        }
    }
}
