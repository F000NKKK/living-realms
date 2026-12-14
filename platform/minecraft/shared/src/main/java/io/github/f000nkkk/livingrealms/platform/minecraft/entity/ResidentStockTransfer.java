package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;

import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/**
 * Exact, single-attempt, homogeneous multi-stack transfers between an ordinary
 * barrel and reserved resident main slots. The host owns authorization,
 * order identity, physical arrival and quarantine. No disk transaction here.
 */
final class ResidentStockTransfer {
    enum Direction { PICKUP, DEPOSIT }
    enum Outcome { APPLIED, NO_EFFECT, UNCERTAIN }

    @FunctionalInterface
    interface Publisher {
        void replace(NonNullList<ItemStack> replacement);
    }

    static final class Plan {
        private final Container stock;
        private final CitizenPocketInventory inventory;
        private final UUID resident;
        private final UUID order;
        private final NonNullList<ItemStack> before;
        private final NonNullList<ItemStack> after;
        private final List<CitizenPocketInventory.Change> cargo;
        private boolean attempted;

        private Plan(Container stock, CitizenPocketInventory inventory, UUID resident, UUID order,
                NonNullList<ItemStack> before, NonNullList<ItemStack> after,
                List<CitizenPocketInventory.Change> cargo) {
            this.stock = stock;
            this.inventory = inventory;
            this.resident = resident;
            this.order = order;
            this.before = before;
            this.after = after;
            this.cargo = cargo;
        }

        /** Capture before publication on the owner thread; encode with native registry ops before cold I/O. */
        ResidentTransferEvidence evidence() {
            return ResidentTransferEvidence.capture(before, after, cargo);
        }

        /** Call on the owner thread; a refused or uncertain attempt cannot be replayed. */
        Outcome publish(Publisher publisher) {
            if (attempted) return Outcome.NO_EFFECT;
            attempted = true;
            if (!matches(stock, before) || !inventory.matchesClaimed(resident, order, cargo))
                return Outcome.NO_EFFECT;
            try {
                publisher.replace(copy(after));
                if (!matches(stock, after) || !inventory.replaceClaimed(resident, order, cargo))
                    return Outcome.UNCERTAIN;
                return Outcome.APPLIED;
            } catch (RuntimeException error) {
                // Publication may have reached either inventory; never infer a clean rollback.
                return Outcome.UNCERTAIN;
            }
        }
    }

    private ResidentStockTransfer() {}

    static Optional<Plan> prepare(Container stock, CitizenPocketInventory inventory, UUID resident,
            UUID order, ItemStack sample, int units, Direction direction) {
        if (stock == null || inventory == null || sample.isEmpty() || units <= 0
                || sample.getCount() > sample.getMaxStackSize() || direction == null
                || !sample.getComponentsPatch().isEmpty()) return Optional.empty();
        var cargo = direction == Direction.PICKUP
                ? inventory.transportLoad(resident, order, sample, units)
                : inventory.transportUnload(resident, order, sample, units);
        if (cargo.isEmpty()) return Optional.empty();
        var before = snapshot(stock);
        var after = copy(before);
        int remaining = units;
        if (direction == Direction.PICKUP) {
            for (int i = 0; i < after.size() && remaining > 0; i++) {
                var stack = after.get(i);
                if (!sameOrdinary(stack, sample)) continue;
                int moved = Math.min(remaining, stack.getCount());
                stack.shrink(moved);
                if (stack.isEmpty()) after.set(i, ItemStack.EMPTY);
                remaining -= moved;
            }
        } else {
            for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                for (int i = 0; i < after.size() && remaining > 0; i++) {
                    var stack = after.get(i);
                    if (stack.isEmpty() != (pass == 1) || (!stack.isEmpty() && !sameOrdinary(stack, sample))
                            || !stock.canPlaceItem(i, sample)) continue;
                    int limit = Math.min(stock.getMaxStackSize(), sample.getMaxStackSize());
                    int moved = Math.min(remaining, Math.max(0, limit - stack.getCount()));
                    if (moved == 0) continue;
                    after.set(i, sample.copyWithCount(stack.getCount() + moved));
                    remaining -= moved;
                }
            }
        }
        if (remaining != 0) return Optional.empty();
        return Optional.of(new Plan(stock, inventory, resident, order, before, after, cargo.orElseThrow()));
    }

    /** Native effect called only inside the core phase publication hold. */
    static CitizenTransportOrders.NativeOutcome execute(ServerLevel world, BarrelBlockEntity barrel,
            CitizenPocketInventory inventory, CitizenTransportOrders.Ticket ticket, ItemStack sample,
            CitizenTransportOrders.Transfer transfer) {
        var direction = transfer == CitizenTransportOrders.Transfer.PICKUP ? Direction.PICKUP : Direction.DEPOSIT;
        var order = ticket.order();
        var plan = prepare(barrel, inventory, ticket.worker(), order.id(), sample, order.units(), direction);
        if (plan.isEmpty()) return CitizenTransportOrders.NativeOutcome.NO_EFFECT;
        return complete(apply(world, barrel, plan.orElseThrow()), inventory, ticket, transfer);
    }

    static CitizenTransportOrders.NativeOutcome complete(Outcome outcome, CitizenPocketInventory inventory,
            CitizenTransportOrders.Ticket ticket, CitizenTransportOrders.Transfer transfer) {
        return switch (outcome) {
            case NO_EFFECT -> CitizenTransportOrders.NativeOutcome.NO_EFFECT;
            case UNCERTAIN -> CitizenTransportOrders.NativeOutcome.UNCERTAIN;
            case APPLIED -> transfer == CitizenTransportOrders.Transfer.DEPOSIT
                    && !inventory.releaseEmptyTransport(ticket.worker(), ticket.order().id())
                    ? CitizenTransportOrders.NativeOutcome.UNCERTAIN : CitizenTransportOrders.NativeOutcome.APPLIED;
        };
    }

    /** The caller must additionally prove stock designation, ownership, worker and arrival. */
    static Outcome apply(ServerLevel world, BarrelBlockEntity barrel, Plan plan) {
        if (!world.getServer().isSameThread() || barrel == null || plan.stock != barrel
                || barrel.getLevel() != world || !(barrel instanceof BarrelInventoryInvoker invoker))
            return Outcome.NO_EFFECT;
        var pos = barrel.getBlockPos();
        if (world.getChunkSource().getChunkNow(Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16)) == null
                || world.getBlockEntity(pos) != barrel) return Outcome.NO_EFFECT;
        return plan.publish(replacement -> {
            invoker.livingRealms$replaceItems(replacement);
            barrel.setChanged();
        });
    }

    private static boolean sameOrdinary(ItemStack stack, ItemStack sample) {
        return !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize()
                && ItemStack.isSameItemSameComponents(stack, sample);
    }

    private static NonNullList<ItemStack> snapshot(Container stock) {
        var result = NonNullList.withSize(stock.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < result.size(); i++) result.set(i, stock.getItem(i).copy());
        return result;
    }

    private static NonNullList<ItemStack> copy(List<ItemStack> items) {
        var result = NonNullList.withSize(items.size(), ItemStack.EMPTY);
        for (int i = 0; i < result.size(); i++) result.set(i, items.get(i).copy());
        return result;
    }

    private static boolean matches(Container stock, List<ItemStack> items) {
        if (stock.getContainerSize() != items.size()) return false;
        for (int i = 0; i < items.size(); i++)
            if (!ItemStack.matches(stock.getItem(i), items.get(i))) return false;
        return true;
    }
}
