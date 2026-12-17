package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Immutable admission plan for loading one native cooking recipe into a
 * furnace-family container. The block entity remains responsible for burning,
 * progress, recipe execution, experience and output production.
 */
final class MinecraftCookingWorkOrder {
    record Slot(int index, ItemStack before, ItemStack after) {
        Slot {
            if (index < 0 || before == null || after == null) {
                throw new IllegalArgumentException("Invalid cooking slot change");
            }
            before = before.copy();
            after = after.copy();
        }

        @Override public ItemStack before() { return before.copy(); }
        @Override public ItemStack after() { return after.copy(); }
    }

    record Plan(MinecraftVanillaRecipes.CookingPlan recipe, int inputSlot, int fuelSlot, int outputSlot,
            List<Slot> guards, List<Slot> slots) {
        Plan {
            if (recipe == null || inputSlot < 0 || fuelSlot < 0 || outputSlot < 0
                    || inputSlot == fuelSlot || inputSlot == outputSlot || fuelSlot == outputSlot) {
                throw new IllegalArgumentException("Invalid cooking work order");
            }
            guards = List.copyOf(guards);
            slots = List.copyOf(slots);
            if (guards.size() != 3 || guards.stream().map(Slot::index).distinct().count() != 3
                    || guards.stream().noneMatch(slot -> slot.index() == inputSlot)
                    || guards.stream().noneMatch(slot -> slot.index() == fuelSlot)
                    || guards.stream().noneMatch(slot -> slot.index() == outputSlot)) {
                throw new IllegalArgumentException("Cooking plan must guard all three distinct slots");
            }
        }
    }

    private MinecraftCookingWorkOrder() {}

    /**
     * Plans delivery without mutating the workstation. If the furnace is already
     * burning, no fuel is required. Otherwise an existing valid fuel stack is
     * reused before requesting a delivery.
     */
    static Plan plan(Container station, int inputSlot, int fuelSlot, int outputSlot,
            MinecraftVanillaRecipes.CookingPlan recipe, ItemStack offeredFuel, boolean burning,
            Predicate<ItemStack> isFuel) {
        if (station == null || recipe == null || offeredFuel == null || isFuel == null
                || inputSlot < 0 || fuelSlot < 0 || outputSlot < 0
                || inputSlot == fuelSlot || inputSlot == outputSlot || fuelSlot == outputSlot
                || inputSlot >= station.getContainerSize() || fuelSlot >= station.getContainerSize()
                || outputSlot >= station.getContainerSize()) return null;

        var input = station.getItem(inputSlot);
        var fuel = station.getItem(fuelSlot);
        var output = station.getItem(outputSlot);
        var expectedInput = recipe.input();
        var expectedOutput = recipe.output();
        if (expectedInput.isEmpty() || expectedInput.getCount() != 1 || expectedOutput.isEmpty()
                || expectedOutput.getCount() > expectedOutput.getMaxStackSize()) return null;

        var nextInput = input.copy();
        if (input.isEmpty()) {
            if (!station.canPlaceItem(inputSlot, expectedInput)) return null;
            nextInput = expectedInput.copy();
        } else if (ItemStack.isSameItemSameComponents(input, expectedInput)
                && input.getCount() < Math.min(station.getMaxStackSize(), input.getMaxStackSize())) {
            nextInput.grow(1);
        } else {
            return null;
        }

        var nextFuel = fuel.copy();
        if (!burning && (fuel.isEmpty() || !isFuel.test(fuel.copy()))) {
            if (!fuel.isEmpty() || offeredFuel.isEmpty() || !isFuel.test(offeredFuel.copy())
                    || !station.canPlaceItem(fuelSlot, offeredFuel)) return null;
            int capacity = Math.min(station.getMaxStackSize(), offeredFuel.getMaxStackSize());
            if (offeredFuel.getCount() > capacity) return null;
            nextFuel = offeredFuel.copy();
        }

        if (!output.isEmpty() && !ItemStack.isSameItemSameComponents(output, expectedOutput)) return null;
        int outputCount = output.getCount() + expectedOutput.getCount();
        int outputLimit = Math.min(station.getMaxStackSize(), expectedOutput.getMaxStackSize());
        if (outputCount > outputLimit) return null;

        var guards = List.of(new Slot(inputSlot, input, input), new Slot(fuelSlot, fuel, fuel),
                new Slot(outputSlot, output, output));
        var changes = new ArrayList<Slot>(2);
        if (!ItemStack.matches(input, nextInput)) changes.add(new Slot(inputSlot, input, nextInput));
        if (!ItemStack.matches(fuel, nextFuel)) changes.add(new Slot(fuelSlot, fuel, nextFuel));
        return new Plan(recipe, inputSlot, fuelSlot, outputSlot, guards, changes);
    }

    /** Recheck recipe identity and every affected slot before publishing the load. */
    static <T extends AbstractCookingRecipe> boolean apply(ServerLevel world, Container station,
            RecipeType<T> type, Plan approved, ItemStack offeredFuel, boolean burning,
            Predicate<ItemStack> isFuel) {
        if (world == null || station == null || approved == null || !world.getServer().isSameThread()
                || !MinecraftVanillaRecipes.current(world, type, approved.recipe().input(), approved.recipe())) {
            return false;
        }
        if (!current(station, approved, offeredFuel, burning, isFuel)) return false;
        for (var slot : approved.slots()) station.setItem(slot.index(), slot.after());
        if (!approved.slots().isEmpty()) station.setChanged();
        return true;
    }

    /** Revalidates all input, fuel and output snapshots without mutating the station. */
    static boolean current(Container station, Plan approved, ItemStack offeredFuel, boolean burning,
            Predicate<ItemStack> isFuel) {
        if (station == null || approved == null || offeredFuel == null || isFuel == null) return false;
        var fresh = plan(station, approved.inputSlot(), approved.fuelSlot(), approved.outputSlot(),
                approved.recipe(), offeredFuel, burning, isFuel);
        if (!same(approved, fresh)) return false;
        return approved.guards().stream().allMatch(guard -> guard.index() < station.getContainerSize()
                && ItemStack.matches(station.getItem(guard.index()), guard.before()));
    }

    private static boolean same(Plan left, Plan right) {
        if (right == null || !left.recipe().recipe().equals(right.recipe().recipe())
                || !ItemStack.matches(left.recipe().input(), right.recipe().input())
                || !ItemStack.matches(left.recipe().output(), right.recipe().output())
                || left.recipe().cookingTime() != right.recipe().cookingTime()
                || Float.compare(left.recipe().experience(), right.recipe().experience()) != 0
                || left.inputSlot() != right.inputSlot() || left.fuelSlot() != right.fuelSlot()
                || left.outputSlot() != right.outputSlot() || left.guards().size() != right.guards().size()
                || left.slots().size() != right.slots().size()) return false;
        for (int i = 0; i < left.guards().size(); i++) {
            var a = left.guards().get(i);
            var b = right.guards().get(i);
            if (a.index() != b.index() || !ItemStack.matches(a.before(), b.before())) return false;
        }
        for (int i = 0; i < left.slots().size(); i++) {
            var a = left.slots().get(i);
            var b = right.slots().get(i);
            if (a.index() != b.index() || !ItemStack.matches(a.before(), b.before())
                    || !ItemStack.matches(a.after(), b.after())) return false;
        }
        return true;
    }
}
