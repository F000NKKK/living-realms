package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

/** Player-sized personal storage belongs to the resident UUID, not its disposable render projection. */
final class CitizenPocketInventory extends SavedData {
    static final int HOTBAR_SLOTS = 9;
    static final int STORAGE_SLOTS = 27;
    static final int SLOTS = HOTBAR_SLOTS + STORAGE_SLOTS;
    private static final int MAX_RESIDENTS = 65_536;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets");

    private record Row(UUID resident, List<ItemStack> stacks) {}

    private static final Codec<Row> ROW = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("resident").forGetter(Row::resident),
            ItemStack.CODEC.listOf(1, SLOTS).fieldOf("stacks").forGetter(Row::stacks)
    ).apply(instance, Row::new));
    static final Codec<CitizenPocketInventory> CODEC = ROW.listOf(0, MAX_RESIDENTS)
            .fieldOf("residents").codec().comapFlatMap(CitizenPocketInventory::decode,
                    pockets -> pockets.rows.entrySet().stream().map(entry -> new Row(entry.getKey(),
                            entry.getValue().getItems().stream().filter(stack -> !stack.isEmpty()).toList())).toList());
    private static final SavedDataType<CitizenPocketInventory> TYPE = new SavedDataType<>(
            ID, CitizenPocketInventory::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<UUID, SimpleContainer> rows = new LinkedHashMap<>();

    private static DataResult<CitizenPocketInventory> decode(List<Row> saved) {
        var pockets = new CitizenPocketInventory();
        for (var row : saved) {
            var slots = new SimpleContainer(SLOTS);
            int i = 0;
            for (var stack : row.stacks()) {
                if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) {
                    return DataResult.error(() -> "Invalid resident pocket stack");
                }
                slots.setItem(i++, stack.copy());
            }
            if (pockets.rows.putIfAbsent(row.resident(), slots) != null) {
                return DataResult.error(() -> "Duplicate resident pocket inventory");
            }
        }
        return DataResult.success(pockets);
    }

    /** Do not accept loot if an existing save failed to load. */
    static CitizenPocketInventory open(MinecraftServer server) {
        var storage = server.getDataStorage();
        var existing = storage.get(TYPE);
        if (existing != null) return existing;
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return null;
        return storage.computeIfAbsent(TYPE);
    }

    boolean canAccept(UUID resident, ItemStack stack) {
        var slots = rows.get(resident);
        return !stack.isEmpty() && (slots == null ? rows.size() < MAX_RESIDENTS : slots.canAddItem(stack));
    }

    ItemStack insert(UUID resident, ItemStack stack) {
        if (!canAccept(resident, stack)) return stack;
        var slots = rows.computeIfAbsent(resident, ignored -> new SimpleContainer(SLOTS));
        var remaining = slots.addItem(stack);
        if (remaining.getCount() != stack.getCount()) setDirty();
        return remaining;
    }

    List<ItemStack> contents(UUID resident) {
        var slots = rows.get(resident);
        if (slots == null) return List.of();
        var items = new ArrayList<ItemStack>(SLOTS);
        for (var stack : slots.getItems()) if (!stack.isEmpty()) items.add(stack.copy());
        return List.copyOf(items);
    }
}
