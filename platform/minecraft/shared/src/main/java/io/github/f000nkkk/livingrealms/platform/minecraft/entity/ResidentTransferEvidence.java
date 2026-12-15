package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Detached exact evidence; observation only, never permission to replay or repair. */
public final class ResidentTransferEvidence {
    private static final int BARREL_SLOTS = 27;

    enum State { BEFORE, AFTER, SPLIT, DIVERGED }

    private record Stack(Optional<ItemStack> item) {
        static Stack of(ItemStack stack) {
            return new Stack(stack.isEmpty() ? Optional.empty() : Optional.of(stack.copy()));
        }
        ItemStack value() { return item.map(ItemStack::copy).orElse(ItemStack.EMPTY); }
        boolean valid() {
            return item.map(stack -> !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize()).orElse(true);
        }
    }

    private static final Codec<Stack> STACK = ItemStack.CODEC.optionalFieldOf("item").codec()
            .xmap(Stack::new, Stack::item);

    private record Cell(int index, Stack before, Stack after) {}
    private static final Codec<Cell> CELL = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("index").forGetter(Cell::index),
            STACK.fieldOf("before").forGetter(Cell::before),
            STACK.fieldOf("after").forGetter(Cell::after)
    ).apply(instance, Cell::new));

    private record Image(List<Stack> before, List<Stack> after, List<Cell> cargo) {}
    private static final Codec<Image> IMAGE = RecordCodecBuilder.create(instance -> instance.group(
            STACK.listOf(1, BARREL_SLOTS).fieldOf("stock_before").forGetter(Image::before),
            STACK.listOf(1, BARREL_SLOTS).fieldOf("stock_after").forGetter(Image::after),
            CELL.listOf(1, CitizenPocketInventory.SLOTS).fieldOf("cargo").forGetter(Image::cargo)
    ).apply(instance, Image::new));

    static final Codec<ResidentTransferEvidence> CODEC = IMAGE.comapFlatMap(image ->
            valid(image) ? DataResult.success(new ResidentTransferEvidence(image))
                    : DataResult.error(() -> "Invalid resident transfer evidence"), evidence -> evidence.image);

    private final Image image;

    private ResidentTransferEvidence(Image image) { this.image = image; }

    static ResidentTransferEvidence capture(List<ItemStack> before, List<ItemStack> after,
            List<CitizenPocketInventory.Change> changes) {
        var image = new Image(before.stream().map(Stack::of).toList(), after.stream().map(Stack::of).toList(),
                changes.stream().map(c -> new Cell(c.index(), Stack.of(c.expected()), Stack.of(c.replacement()))).toList());
        if (!valid(image)) throw new IllegalArgumentException("Invalid transfer evidence");
        return new ResidentTransferEvidence(image);
    }

    private static boolean valid(Image image) {
        if (image.before().isEmpty() || image.before().size() > BARREL_SLOTS
                || image.before().size() != image.after().size()
                || image.cargo().isEmpty() || image.cargo().size() > CitizenPocketInventory.SLOTS
                || image.before().stream().anyMatch(s -> !s.valid()) || image.after().stream().anyMatch(s -> !s.valid()))
            return false;
        boolean stockChanged = false;
        for (int i = 0; i < image.before().size(); i++)
            stockChanged |= !ItemStack.matches(image.before().get(i).value(), image.after().get(i).value());
        var seen = new HashSet<Integer>();
        for (var cell : image.cargo()) {
            if (cell.index() < 0 || cell.index() >= CitizenPocketInventory.SLOTS || !seen.add(cell.index())
                    || !cell.before().valid() || !cell.after().valid()
                    || ItemStack.matches(cell.before().value(), cell.after().value())) return false;
        }
        return stockChanged;
    }

    /** Decode only bounded, verified journal bytes on the native registry owner. */
    public static Optional<ResidentTransferEvidence> decode(byte[] bytes,
            com.mojang.serialization.DynamicOps<com.google.gson.JsonElement> ops,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected) {
        if (bytes.length == 0 || bytes.length >
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.MAX_EVIDENCE_BYTES)
            return Optional.empty();
        try {
            var json = com.google.gson.JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            return CODEC.parse(ops, json).result().filter(evidence -> evidence.authenticates(selected));
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    /** Every changed slot must conserve the exact ordinary resource in the selected direction. */
    boolean authenticates(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected) {
        var resource = selected.order().resource().toString();
        boolean pickup = selected.transfer()
                == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP;
        long stockDelta = 0;
        long cargoDelta = 0;
        for (int i = 0; i < image.before().size(); i++) {
            var before = image.before().get(i).value();
            var after = image.after().get(i).value();
            if (ItemStack.matches(before, after)) continue;
            if (!ordinary(before, resource) || !ordinary(after, resource)) return false;
            int delta = after.getCount() - before.getCount();
            if (pickup ? delta >= 0 : delta <= 0) return false;
            stockDelta += delta;
        }
        for (var cell : image.cargo()) {
            var before = cell.before().value();
            var after = cell.after().value();
            if (!ordinary(before, resource) || !ordinary(after, resource)) return false;
            if (pickup ? !before.isEmpty() || after.isEmpty() : before.isEmpty() || !after.isEmpty()) return false;
            cargoDelta += after.getCount() - before.getCount();
        }
        long expected = pickup ? selected.order().units() : -(long) selected.order().units();
        return cargoDelta == expected && stockDelta == -expected;
    }

    private static boolean ordinary(ItemStack stack, String resource) {
        if (stack.isEmpty()) return true;
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key != null && resource.equals(key.toString()) && stack.getComponentsPatch().isEmpty();
    }

    /**
     * Whole stock and all exact reserved cargo slots must agree. A missing claim
     * (including a previously released claim) is deliberately not proof of delivery.
     */
    State observe(Container stock, CitizenPocketInventory inventory, UUID resident, UUID order) {
        if (stock == null || inventory == null) return State.DIVERGED;
        boolean stockBefore = matches(stock, image.before());
        boolean stockAfter = matches(stock, image.after());
        var forward = new ArrayList<CitizenPocketInventory.Change>(image.cargo().size());
        var reverse = new ArrayList<CitizenPocketInventory.Change>(image.cargo().size());
        for (var cell : image.cargo()) {
            forward.add(new CitizenPocketInventory.Change(cell.index(), cell.before().value(), cell.after().value()));
            reverse.add(new CitizenPocketInventory.Change(cell.index(), cell.after().value(), cell.before().value()));
        }
        boolean cargoBefore = inventory.matchesAllClaimed(resident, order, forward);
        boolean cargoAfter = inventory.matchesAllClaimed(resident, order, reverse);
        if (stockBefore && cargoBefore) return State.BEFORE;
        if (stockAfter && cargoAfter) return State.AFTER;
        if ((stockBefore && cargoAfter) || (stockAfter && cargoBefore)) return State.SPLIT;
        return State.DIVERGED;
    }

    /** Exact saved cargo after-image; every cell must still belong to this order. */
    boolean matchesCargoAfter(CitizenPocketInventory inventory, UUID resident, UUID order) {
        var reverse = new ArrayList<CitizenPocketInventory.Change>(image.cargo().size());
        for (var cell : image.cargo()) {
            reverse.add(new CitizenPocketInventory.Change(cell.index(), cell.after().value(), cell.before().value()));
        }
        return inventory.matchesAllClaimed(resident, order, reverse)
                && inventory.exclusiveTransportClaim(resident, order);
    }

    /** Exact deposit release observation, separate from ordinary AFTER custody evidence. */
    CitizenPocketInventory.DepositClaims depositClaims(CitizenPocketInventory inventory,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected) {
        if (selected.transfer() != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT
                || !authenticates(selected)) return CitizenPocketInventory.DepositClaims.CONFLICT;
        return inventory.depositClaims(selected.worker(), selected.order().id(),
                image.cargo().stream().map(Cell::index).toList());
    }

    /** Owner-only primitive after independent durable release authorization. No cargo mutation. */
    boolean releaseConfirmedDeposit(CitizenPocketInventory inventory,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected) {
        if (selected.transfer() != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT
                || !authenticates(selected)) return false;
        return inventory.releaseConfirmedDeposit(selected.worker(), selected.order().id(),
                image.cargo().stream().map(Cell::index).toList());
    }

    /** Detached full saved stock image, including unchanged and empty cells. No custody authority. */
    public boolean matchesStockAfter(List<ItemStack> stock) {
        if (stock.size() != BARREL_SLOTS || image.after().size() != BARREL_SLOTS) return false;
        for (int i = 0; i < BARREL_SLOTS; i++) {
            if (!ItemStack.matches(stock.get(i), image.after().get(i).value())) return false;
        }
        return true;
    }

    private static boolean matches(Container stock, List<Stack> expected) {
        if (stock.getContainerSize() != expected.size()) return false;
        for (int i = 0; i < expected.size(); i++)
            if (!ItemStack.matches(stock.getItem(i), expected.get(i).value())) return false;
        return true;
    }
}
