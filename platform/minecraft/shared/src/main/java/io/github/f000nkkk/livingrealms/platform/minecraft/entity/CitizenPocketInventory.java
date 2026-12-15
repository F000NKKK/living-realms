package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftWorkCargo;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import static java.util.Objects.requireNonNull;

/** Owner-thread resident storage with stable player-sized slots and durable whole-slot claims. */
final class CitizenPocketInventory extends SavedData {
    static final int HOTBAR_SLOTS = 9;
    static final int STORAGE_SLOTS = 27;
    static final int SLOTS = HOTBAR_SLOTS + STORAGE_SLOTS;
    private static final int MAX_RESIDENTS = 65_536;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets");

    private record Cell(int index, Optional<ItemStack> stack, Optional<UUID> claim) {}
    private record Row(UUID resident, List<ItemStack> legacy, List<Cell> slots, int selected, Optional<UUID> workSettlement) {}

    private static final Codec<Cell> CELL = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("index").forGetter(Cell::index),
            ItemStack.CODEC.optionalFieldOf("stack").forGetter(Cell::stack),
            UUIDUtil.CODEC.optionalFieldOf("claim").forGetter(Cell::claim)
    ).apply(instance, Cell::new));
    private static final Codec<Row> ROW = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("resident").forGetter(Row::resident),
            ItemStack.CODEC.listOf(0, SLOTS).optionalFieldOf("stacks", List.of()).forGetter(Row::legacy),
            CELL.listOf(0, SLOTS).optionalFieldOf("slots", List.of()).forGetter(Row::slots),
            Codec.INT.optionalFieldOf("selected", 0).forGetter(Row::selected),
            UUIDUtil.CODEC.optionalFieldOf("work_settlement").forGetter(Row::workSettlement)
    ).apply(instance, Row::new));
    static final Codec<CitizenPocketInventory> CODEC = ROW.listOf(0, MAX_RESIDENTS)
            .fieldOf("residents").codec().comapFlatMap(CitizenPocketInventory::decode,
                    CitizenPocketInventory::snapshot);
    private static final SavedDataType<CitizenPocketInventory> TYPE = new SavedDataType<>(
            ID, CitizenPocketInventory::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private static final class Inventory {
        final SimpleContainer slots = new SimpleContainer(SLOTS);
        final UUID[] claims = new UUID[SLOTS];
        // Only slots from the decoded archive. Any later claim change invalidates its bit.
        long coldTransportMask;
        int selected;
        UUID workSettlement;
    }

    private final Map<UUID, Inventory> rows = new LinkedHashMap<>();
    private final LinkedHashSet<UUID> coldTransportResidents = new LinkedHashSet<>();
    // Derived only from the authoritative cells; no separately persisted counter.
    private final Map<UUID, Integer> claimCounts = new HashMap<>();

    private static boolean indexValid(int index) { return index >= 0 && index < SLOTS; }
    private static boolean selectedValid(int index) { return index >= 0 && index < HOTBAR_SLOTS; }
    private static boolean validStack(ItemStack stack) {
        return !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    private List<Row> snapshot() {
        var result = new ArrayList<Row>(rows.size());
        for (var entry : rows.entrySet()) {
            var inventory = entry.getValue();
            var cells = new ArrayList<Cell>(SLOTS);
            for (int i = 0; i < SLOTS; i++) {
                var stack = inventory.slots.getItem(i);
                var claim = inventory.claims[i];
                if (!stack.isEmpty() || claim != null) {
                    cells.add(new Cell(i, stack.isEmpty() ? Optional.empty() : Optional.of(stack.copy()),
                            Optional.ofNullable(claim)));
                }
            }
            if (!cells.isEmpty() || inventory.selected != 0)
                result.add(new Row(entry.getKey(), List.of(), List.copyOf(cells), inventory.selected,
                        Optional.ofNullable(inventory.workSettlement)));
        }
        return List.copyOf(result);
    }

    private static DataResult<CitizenPocketInventory> decode(List<Row> saved) {
        var pockets = new CitizenPocketInventory();
        for (var row : saved) {
            if (!selectedValid(row.selected()) || (!row.legacy().isEmpty() && !row.slots().isEmpty()))
                return DataResult.error(() -> "Invalid resident inventory format");
            var inventory = new Inventory();
            inventory.selected = row.selected();
            int i = 0;
            for (var stack : row.legacy()) {
                if (!validStack(stack)) return DataResult.error(() -> "Invalid resident pocket stack");
                inventory.slots.setItem(i++, stack.copy());
            }
            var seen = new HashSet<Integer>();
            for (var cell : row.slots()) {
                if (!indexValid(cell.index()) || !seen.add(cell.index())
                        || (cell.stack().isEmpty() && cell.claim().isEmpty())
                        || cell.stack().filter(stack -> !validStack(stack)).isPresent())
                    return DataResult.error(() -> "Invalid or duplicate resident inventory slot");
                inventory.slots.setItem(cell.index(), cell.stack().map(ItemStack::copy).orElse(ItemStack.EMPTY));
                pockets.setClaim(inventory, cell.index(), cell.claim().orElse(null));
            }
            inventory.workSettlement = row.workSettlement().orElse(null);
            var workClaim = workClaim(row.resident());
            int workCount = 0;
            for (int index = 0; index < SLOTS; index++) {
                if (!workClaim.equals(inventory.claims[index])) continue;
                workCount++;
                var stack = inventory.slots.getItem(index);
                if (!stack.isEmpty() && !MinecraftWorkCargo.recoverable(stack))
                    return DataResult.error(() -> "Invalid resident work stack");
            }
            for (int index = 0; index < SLOTS; index++) {
                var claim = inventory.claims[index];
                if (claim != null && !workClaim.equals(claim)) inventory.coldTransportMask |= 1L << index;
            }
            if (inventory.coldTransportMask != 0) pockets.coldTransportResidents.add(row.resident());
            if (workCount != (inventory.workSettlement == null ? 0 : 1))
                return DataResult.error(() -> "Invalid resident work claim");
            if (pockets.rows.putIfAbsent(row.resident(), inventory) != null)
                return DataResult.error(() -> "Duplicate resident pocket inventory");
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

    private Inventory admit(UUID resident) {
        var current = rows.get(requireNonNull(resident));
        if (current != null) return current;
        if (rows.size() >= MAX_RESIDENTS) return null;
        var next = new Inventory();
        rows.put(resident, next);
        return next;
    }

    private static int room(ItemStack existing, ItemStack offered) {
        if (existing.isEmpty()) return offered.getMaxStackSize();
        return ItemStack.isSameItemSameComponents(existing, offered)
                ? Math.max(0, existing.getMaxStackSize() - existing.getCount()) : 0;
    }

    boolean canAccept(UUID resident, ItemStack stack) {
        if (stack.isEmpty()) return false;
        var inventory = rows.get(resident);
        if (inventory == null) return rows.size() < MAX_RESIDENTS;
        for (int i = 0; i < SLOTS; i++) {
            if (inventory.claims[i] == null && room(inventory.slots.getItem(i), stack) > 0) return true;
        }
        return false;
    }

    /** Ordinary loose finds cannot modify an occupied or empty slot claimed by work. */
    ItemStack insert(UUID resident, ItemStack stack) {
        if (!canAccept(resident, stack)) return stack;
        var inventory = admit(resident);
        int remaining = stack.getCount();
        for (int pass = 0; pass < 2 && remaining > 0; pass++) {
            for (int i = 0; i < SLOTS && remaining > 0; i++) {
                var existing = inventory.slots.getItem(i);
                if (inventory.claims[i] != null || existing.isEmpty() != (pass == 1)) continue;
                int moved = Math.min(remaining, room(existing, stack));
                if (moved == 0) continue;
                inventory.slots.setItem(i, stack.copyWithCount(existing.getCount() + moved));
                remaining -= moved;
            }
        }
        if (remaining == stack.getCount()) return stack;
        setDirty();
        return remaining == 0 ? ItemStack.EMPTY : stack.copyWithCount(remaining);
    }

    int selected(UUID resident) {
        var inventory = rows.get(resident);
        return inventory == null ? 0 : inventory.selected;
    }

    boolean select(UUID resident, int index) {
        if (!selectedValid(index)) return false;
        var inventory = admit(resident);
        if (inventory == null) return false;
        if (inventory.selected != index) {
            inventory.selected = index;
            setDirty();
        }
        return true;
    }

    ItemStack slot(UUID resident, int index) {
        var inventory = rows.get(resident);
        return inventory == null || !indexValid(index) ? ItemStack.EMPTY : inventory.slots.getItem(index).copy();
    }

    Optional<UUID> claim(UUID resident, int index) {
        var inventory = rows.get(resident);
        return inventory == null || !indexValid(index) ? Optional.empty() : Optional.ofNullable(inventory.claims[index]);
    }

    /**
     * All-or-nothing whole-slot hold. Empty slots may be held for incoming cargo.
     * Caller must authenticate order and resident; no native transport is performed here.
     */
    boolean reserve(UUID resident, UUID order, List<Integer> indexes) {
        requireNonNull(order);
        if (workClaim(resident).equals(order) || indexes.isEmpty() || indexes.size() > SLOTS) return false;
        var unique = new HashSet<Integer>();
        for (int index : indexes) {
            if (!indexValid(index) || !unique.add(index)) return false;
        }
        var inventory = admit(resident);
        if (inventory == null) return false;
        for (int index : indexes) {
            if (inventory.claims[index] != null) return false;
        }
        for (int index : indexes) setClaim(inventory, index, order);
        setDirty();
        return true;
    }

    /** Conservative transport capacity: only unclaimed empty slots, never personal stacks. */
    int transportRoom(UUID resident, ItemStack sample) {
        if (!validStack(sample)) return 0;
        var inventory = rows.get(resident);
        if (inventory == null) return rows.size() >= MAX_RESIDENTS ? 0 : SLOTS * sample.getMaxStackSize();
        int free = 0;
        for (int i = 0; i < SLOTS; i++)
            if (inventory.claims[i] == null && inventory.slots.getItem(i).isEmpty()) free++;
        return free * sample.getMaxStackSize();
    }

    /** Hold exactly enough empty main slots for a homogeneous cargo. No inventory debit here. */
    boolean reserveTransport(UUID resident, UUID order, ItemStack sample, int units) {
        requireNonNull(order);
        if (units <= 0 || units > transportRoom(resident, sample)
                || workClaim(resident).equals(order) || hasClaim(order)) return false;
        var inventory = admit(resident);
        if (inventory == null) return false;
        var indexes = new ArrayList<Integer>();
        int remaining = units;
        for (int i = 0; i < SLOTS; i++) {
            if (order.equals(inventory.claims[i])) return false;
            if (remaining > 0 && inventory.claims[i] == null && inventory.slots.getItem(i).isEmpty()) {
                indexes.add(i);
                remaining -= Math.min(remaining, sample.getMaxStackSize());
            }
        }
        return remaining == 0 && reserve(resident, order, indexes);
    }

    /**
     * Rollback of a freshly made, unpublished reservation on the same owner turn.
     * Caller independently proves no transfer attempt began. No occupied or
     * foreign claims can be cleared; an already absent reservation is harmless.
     */
    boolean releaseUnpublishedTransport(UUID resident, UUID order) {
        requireNonNull(resident);
        requireNonNull(order);
        if (!exclusiveTransportClaim(resident, order) || workClaim(resident).equals(order)) return false;
        return !hasClaim(order) || (releaseEmptyTransport(resident, order) && !hasClaim(order));
    }

    /** Detached exact load plan; caller must coordinate with an authenticated native stock transaction. */
    Optional<List<Change>> transportLoad(UUID resident, UUID order, ItemStack sample, int units) {
        requireNonNull(order);
        var inventory = rows.get(resident);
        if (inventory == null || !validStack(sample) || units <= 0 || workClaim(resident).equals(order))
            return Optional.empty();
        var changes = new ArrayList<Change>();
        int remaining = units;
        for (int i = 0; i < SLOTS; i++) {
            if (!order.equals(inventory.claims[i])) continue;
            if (!inventory.slots.getItem(i).isEmpty() || remaining == 0) return Optional.empty();
            int amount = Math.min(remaining, sample.getMaxStackSize());
            changes.add(new Change(i, ItemStack.EMPTY, sample.copyWithCount(amount)));
            remaining -= amount;
        }
        return remaining == 0 ? Optional.of(List.copyOf(changes)) : Optional.empty();
    }

    /** Only the exact claimed cargo may be unloaded; personal or other orders' items are excluded. */
    Optional<List<Change>> transportUnload(UUID resident, UUID order, ItemStack sample, int units) {
        requireNonNull(order);
        var inventory = rows.get(resident);
        if (inventory == null || !validStack(sample) || units <= 0 || workClaim(resident).equals(order))
            return Optional.empty();
        var changes = new ArrayList<Change>();
        long count = 0;
        for (int i = 0; i < SLOTS; i++) {
            if (!order.equals(inventory.claims[i])) continue;
            var stack = inventory.slots.getItem(i);
            if (!validStack(stack) || !ItemStack.isSameItemSameComponents(stack, sample)) return Optional.empty();
            count += stack.getCount();
            changes.add(new Change(i, stack, ItemStack.EMPTY));
        }
        return count == units ? Optional.of(List.copyOf(changes)) : Optional.empty();
    }

    enum DepositClaims { HELD, RELEASED, CONFLICT }

    /**
     * Classify exact empty deposit cells. No missing/foreign/partial claim is
     * interpreted as a completed delivery. RELEASED is only a local observation;
     * a separate durable completion and release protocol must authorize it.
     */
    DepositClaims depositClaims(UUID resident, UUID order, List<Integer> expected) {
        requireNonNull(resident);
        requireNonNull(order);
        if (workClaim(resident).equals(order) || expected.isEmpty() || expected.size() > SLOTS
                || !exclusiveTransportClaim(resident, order)) return DepositClaims.CONFLICT;
        var seen = new HashSet<Integer>();
        for (int index : expected) {
            if (!indexValid(index) || !seen.add(index)) return DepositClaims.CONFLICT;
        }
        var inventory = rows.get(resident);
        // Empty unclaimed inventories may be omitted by the native archive codec.
        if (inventory == null) return DepositClaims.RELEASED;
        int held = 0;
        for (int index = 0; index < SLOTS; index++) {
            var claim = inventory.claims[index];
            if (seen.contains(index)) {
                if (!inventory.slots.getItem(index).isEmpty()
                        || (claim != null && !order.equals(claim))) return DepositClaims.CONFLICT;
                if (order.equals(claim)) held++;
            } else if (order.equals(claim)) {
                return DepositClaims.CONFLICT;
            }
        }
        if (held == expected.size()) return DepositClaims.HELD;
        return held == 0 ? DepositClaims.RELEASED : DepositClaims.CONFLICT;
    }

    /**
     * Exact, idempotent native release primitive. The host must first establish
     * durable completion and hold the resident against competing inventory work.
     * No items are removed; conflicting or partial reservations remain untouched.
     */
    boolean releaseConfirmedDeposit(UUID resident, UUID order, List<Integer> expected) {
        return switch (depositClaims(resident, order, expected)) {
            case CONFLICT -> false;
            case RELEASED -> true;
            case HELD -> release(resident, order) == expected.size();
        };
    }

    /** Do not release transport holds while there are still physical items in them. */
    boolean releaseEmptyTransport(UUID resident, UUID order) {
        requireNonNull(order);
        var inventory = rows.get(resident);
        if (inventory == null || workClaim(resident).equals(order)) return false;
        for (int i = 0; i < SLOTS; i++)
            if (order.equals(inventory.claims[i]) && !inventory.slots.getItem(i).isEmpty()) return false;
        return release(resident, order) > 0;
    }

    record Change(int index, ItemStack expected, ItemStack replacement) {
        Change {
            expected = requireNonNull(expected).copy();
            replacement = requireNonNull(replacement).copy();
        }
    }

    /** Exact claim and before-image required. The host owns the physical transfer protocol. */
    boolean replaceClaimed(UUID resident, UUID order, int index, ItemStack expected, ItemStack replacement) {
        return replaceClaimed(resident, order, List.of(new Change(index, expected, replacement)));
    }

    /** Validate the entire detached before-image, without changing any slot. */
    boolean matchesClaimed(UUID resident, UUID order, List<Change> changes) {
        requireNonNull(order);
        var inventory = rows.get(resident);
        if (workClaim(resident).equals(order) || inventory == null || changes.isEmpty() || changes.size() > SLOTS) return false;
        var seen = new HashSet<Integer>();
        for (var change : changes) {
            int index = change.index();
            if (!indexValid(index) || !seen.add(index) || !order.equals(inventory.claims[index])
                    || !ItemStack.matches(inventory.slots.getItem(index), change.expected())
                    || (!change.replacement().isEmpty() && !validStack(change.replacement()))) return false;
        }
        return true;
    }

    /** Cold archive validation: no other resident may hold cells of this same order. */
    boolean exclusiveTransportClaim(UUID resident, UUID order) {
        int global = claimCounts.getOrDefault(requireNonNull(order), 0);
        var inventory = rows.get(resident);
        int local = 0;
        if (inventory != null) {
            for (var claim : inventory.claims) {
                if (order.equals(claim)) local++;
            }
        }
        return local == global;
    }

    /** Constant-time owner query, including all unloaded residents and legacy work claims. */
    boolean hasClaim(UUID order) {
        return claimCounts.containsKey(requireNonNull(order));
    }

    private void setClaim(Inventory inventory, int index, UUID next) {
        var previous = inventory.claims[index];
        if (java.util.Objects.equals(previous, next)) return;
        inventory.coldTransportMask &= ~(1L << index);
        if (previous != null) {
            int remaining = claimCounts.get(previous) - 1;
            if (remaining == 0) claimCounts.remove(previous);
            else claimCounts.put(previous, remaining);
        }
        if (next != null) claimCounts.merge(next, 1, Math::addExact);
        inventory.claims[index] = next;
    }

    /**
     * At most one resident (36 slots) per owner turn, from the cold decode only.
     * Every cell for an order must still be cold, exclusively held by this resident
     * and empty. Unknown, nonempty, mixed or foreign claims remain untouched.
     * The supplied predicate must be a pure observation of a reconciled domain.
     * A rejected row is not repeatedly scanned; it can be reconsidered on restart.
     */
    int recoverColdOrphans(java.util.function.Predicate<UUID> eligible) {
        requireNonNull(eligible);
        var cursor = coldTransportResidents.iterator();
        if (!cursor.hasNext()) return 0;
        var resident = cursor.next();
        var inventory = rows.get(resident);
        if (inventory == null) {
            cursor.remove();
            return 0;
        }
        int released = 0;
        // A 36-bit working mask avoids per-order allocation and duplicate observations.
        long remaining = inventory.coldTransportMask;
        while (remaining != 0) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= ~(1L << index);
            var order = inventory.claims[index];
            if (order == null || workClaim(resident).equals(order)) continue;
            boolean allColdEmpty = true;
            for (int i = 0; i < SLOTS; i++) {
                if (!order.equals(inventory.claims[i])) continue;
                remaining &= ~(1L << i);
                if ((inventory.coldTransportMask & (1L << i)) == 0
                        || !inventory.slots.getItem(i).isEmpty()) allColdEmpty = false;
            }
            if (allColdEmpty && exclusiveTransportClaim(resident, order) && eligible.test(order)) {
                released += release(resident, order);
            }
        }
        inventory.coldTransportMask = 0;
        cursor.remove();
        return released;
    }

    /** Evidence must cover every reserved cell; extra claims are a divergent custody state. */
    boolean matchesAllClaimed(UUID resident, UUID order, List<Change> changes) {
        if (!matchesClaimed(resident, order, changes)) return false;
        int count = 0;
        for (var claim : rows.get(resident).claims) if (order.equals(claim)) count++;
        return count == changes.size();
    }

    /** Validate every changed slot before publishing any change to the resident inventory. */
    boolean replaceClaimed(UUID resident, UUID order, List<Change> changes) {
        if (!matchesClaimed(resident, order, changes)) return false;
        var inventory = rows.get(resident);
        for (var change : changes) inventory.slots.setItem(change.index(), change.replacement().copy());
        setDirty();
        return true;
    }

    /** Caller must have resolved custody before releasing; does not delete stored items. */
    int release(UUID resident, UUID order) {
        requireNonNull(order);
        var inventory = rows.get(resident);
        if (workClaim(resident).equals(order) || inventory == null) return 0;
        int released = 0;
        for (int i = 0; i < SLOTS; i++) {
            if (order.equals(inventory.claims[i])) {
                setClaim(inventory, i, null);
                released++;
            }
        }
        if (released > 0) setDirty();
        return released;
    }

    private static UUID workClaim(UUID resident) {
        return UUID.nameUUIDFromBytes(("livingrealms:legacy_work:" + resident)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The old job API sees one actual reserved main slot, never additional storage. */
    WorkView workView(UUID resident, UUID settlement) {
        requireNonNull(resident);
        requireNonNull(settlement);
        var inventory = rows.get(resident);
        if (inventory != null && inventory.workSettlement != null
                && !settlement.equals(inventory.workSettlement)) return null;
        return new WorkView(resident, settlement);
    }

    final class WorkView implements Container {
        private final UUID resident;
        private final UUID settlement;
        private final UUID claim;

        private WorkView(UUID resident, UUID settlement) {
            this.resident = resident;
            this.settlement = settlement;
            claim = workClaim(resident);
        }

        private int index(Inventory inventory) {
            if (inventory == null || !settlement.equals(inventory.workSettlement)) return -1;
            for (int i = 0; i < SLOTS; i++) if (claim.equals(inventory.claims[i])) return i;
            return -1;
        }

        /** Call before any native source debit, harvest or loose item pickup. */
        boolean prepare() {
            var inventory = admit(resident);
            if (inventory == null) return false;
            if (index(inventory) >= 0) return true;
            if (inventory.workSettlement != null) return false;
            for (int i = 0; i < SLOTS; i++) {
                if (inventory.claims[i] == null && inventory.slots.getItem(i).isEmpty()) {
                    setClaim(inventory, i, claim);
                    inventory.workSettlement = settlement;
                    setDirty();
                    return true;
                }
            }
            return false;
        }

        void releaseEmpty() {
            var inventory = rows.get(resident);
            int index = index(inventory);
            if (index < 0 || !inventory.slots.getItem(index).isEmpty()) return;
            setClaim(inventory, index, null);
            inventory.workSettlement = null;
            setDirty();
        }

        @Override public int getContainerSize() { return 1; }
        @Override public boolean isEmpty() { return getItem(0).isEmpty(); }
        @Override public ItemStack getItem(int slot) {
            var inventory = rows.get(resident);
            int index = index(inventory);
            return slot == 0 && index >= 0 ? inventory.slots.getItem(index) : ItemStack.EMPTY;
        }
        @Override public ItemStack removeItem(int slot, int amount) {
            if (slot != 0 || amount <= 0) return ItemStack.EMPTY;
            var held = getItem(0);
            if (held.isEmpty()) return ItemStack.EMPTY;
            var removed = held.split(amount);
            if (held.isEmpty()) setItem(0, ItemStack.EMPTY);
            else setChanged();
            return removed;
        }
        @Override public ItemStack removeItemNoUpdate(int slot) {
            var held = getItem(slot);
            if (!held.isEmpty()) setItem(0, ItemStack.EMPTY);
            return held;
        }
        @Override public void setItem(int slot, ItemStack stack) {
            var inventory = rows.get(resident);
            int index = index(inventory);
            if (slot != 0 || index < 0) {
                if (!stack.isEmpty()) throw new IllegalStateException("Work slot not prepared");
                return;
            }
            if (!stack.isEmpty() && !validStack(stack)) throw new IllegalArgumentException("Invalid work stack");
            inventory.slots.setItem(index, stack);
            setChanged();
        }
        @Override public void setChanged() { setDirty(); }
        @Override public boolean stillValid(Player player) { return false; }
        @Override public void clearContent() { setItem(0, ItemStack.EMPTY); }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot == 0 && index(rows.get(resident)) >= 0 && MinecraftWorkCargo.recoverable(stack);
        }
    }

    List<ItemStack> contents(UUID resident) {
        var inventory = rows.get(resident);
        if (inventory == null) return List.of();
        var items = new ArrayList<ItemStack>(SLOTS);
        for (var stack : inventory.slots.getItems()) if (!stack.isEmpty()) items.add(stack.copy());
        return List.copyOf(items);
    }
}
