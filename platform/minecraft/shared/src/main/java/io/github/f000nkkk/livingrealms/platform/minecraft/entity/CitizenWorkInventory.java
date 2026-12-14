package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftWorkCargo;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

/** The native projection is noSave; real work items belong to the resident UUID. */
final class CitizenWorkInventory extends SavedData {
    static final int CAPACITY = 8192;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "citizen_work_cargo");
    private record Row(UUID resident, UUID settlement, ItemStack stack) {}
    private record Slot(UUID settlement, SimpleContainer container) {}

    private static final Codec<Row> ROW = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("resident").forGetter(Row::resident),
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Row::settlement),
            ItemStack.CODEC.fieldOf("stack").forGetter(Row::stack)
    ).apply(instance, Row::new));
    static final Codec<CitizenWorkInventory> CODEC = ROW.listOf(0, CAPACITY)
            .fieldOf("cargo").codec().comapFlatMap(CitizenWorkInventory::decode,
                    inventory -> inventory.slots.entrySet().stream()
                            .filter(entry -> !entry.getValue().container().getItem(0).isEmpty())
                            .map(entry -> new Row(entry.getKey(), entry.getValue().settlement(),
                                    entry.getValue().container().getItem(0).copy())).toList());
    private static final SavedDataType<CitizenWorkInventory> TYPE = new SavedDataType<>(
            ID, CitizenWorkInventory::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<UUID, Slot> slots = new LinkedHashMap<>();

    private static DataResult<CitizenWorkInventory> decode(List<Row> rows) {
        var result = new CitizenWorkInventory();
        for (var row : rows) {
            if (!MinecraftWorkCargo.recoverable(row.stack()) || result.slots.containsKey(row.resident())) {
                return DataResult.error(() -> "Invalid or duplicate resident work cargo");
            }
            result.slots.put(row.resident(), result.newSlot(row.settlement(), row.stack().copy()));
        }
        return DataResult.success(result);
    }

    private Slot newSlot(UUID settlement, ItemStack stack) {
        var container = new SimpleContainer(1) {
            @Override
            public void setChanged() {
                super.setChanged();
                CitizenWorkInventory.this.setDirty();
            }
        };
        if (!stack.isEmpty()) container.setItem(0, stack);
        return new Slot(settlement, container);
    }

    static CitizenWorkInventory open(MinecraftServer server) {
        var storage = server.getDataStorage();
        var existing = storage.get(TYPE);
        if (existing != null) return existing;
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return null;
        return storage.computeIfAbsent(TYPE);
    }

    /** Read the old archive without admitting a new legacy slot. */
    boolean accepts(UUID resident, UUID settlement) {
        var slot = slots.get(resident);
        return slot == null || slot.settlement().equals(settlement);
    }

    SimpleContainer existing(UUID resident) {
        var slot = slots.get(resident);
        return slot == null ? null : slot.container();
    }

    /** Recreated projections borrow the same authoritative slot, never a copy. */
    SimpleContainer bind(UUID resident, UUID settlement) {
        var slot = slots.get(resident);
        if (slot != null) return slot.settlement().equals(settlement) ? slot.container() : null;
        if (slots.size() >= CAPACITY) return null;
        slot = newSlot(settlement, ItemStack.EMPTY);
        slots.put(resident, slot);
        return slot.container();
    }
}
