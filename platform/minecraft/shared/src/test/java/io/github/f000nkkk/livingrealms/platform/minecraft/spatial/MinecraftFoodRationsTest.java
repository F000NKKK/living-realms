package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftFoodRationsTest {
    private static final UUID ID = new UUID(0, 1);
    private static final UUID OWNER = new UUID(0, 2);
    private static final UUID A = new UUID(0, 10);
    private static final UUID B = new UUID(0, 11);
    private static final BlockPoint FIRST = new BlockPoint(3, 64, 4);
    private static final BlockPoint SECOND = new BlockPoint(5, 64, 4);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32));
    private static final Settlement SETTLEMENT = new Settlement(ID, OWNER,
            new NamespacedId("minecraft", "overworld"), PLOT, new Revision(1));

    private static MinecraftFoodRations enabled() {
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        return ledger;
    }

    private static void visit(MinecraftFoodRations ledger, long day, UUID citizen, int units) {
        ledger.prepareMeal(ledger.get(ID), day, citizen, units).publish();
    }

    private static MinecraftFoodRations roundTrip(MinecraftFoodRations ledger) {
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        return MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
    }

    @Test
    void persistsExactIndividualObservationsAndPreventsRepeatedMeals() {
        var ledger = enabled();
        assertFalse(ledger.due(null, 1, A));
        assertTrue(ledger.due(ledger.get(ID), 1, B));
        visit(ledger, 1, B, 0);
        assertEquals(-1, ledger.get(ID).units(A, 1));
        assertEquals(-1, ledger.get(ID).knownDebt(A, 1));
        assertEquals(0, ledger.get(ID).units(B, 1));
        assertEquals(3, ledger.get(ID).debt(B));
        visit(ledger, 1, A, 3);
        assertEquals(6, ledger.get(ID).demand());
        assertEquals(3, ledger.get(ID).consumed());
        var restored = roundTrip(ledger);
        assertEquals(3, restored.get(ID).units(A, 1));
        assertEquals(0, restored.get(ID).units(B, 1));
        assertFalse(restored.due(restored.get(ID), 1, A));
        assertFalse(restored.due(restored.get(ID), 1, B));
        assertFalse(restored.due(restored.get(ID), 0, A));
        assertTrue(restored.enable(SETTLEMENT, SECOND));
        assertFalse(restored.due(restored.get(ID), 1, A));
        assertTrue(restored.get(ID).matches(SETTLEMENT, SECOND));
        assertTrue(restored.due(restored.get(ID), 2, A));
    }

    @Test
    void unobservedDaysDoNotCreateHungerAndOnlyFullMealsRecoverDebt() {
        var ledger = enabled();
        visit(ledger, 1, A, 0);
        assertEquals(3, ledger.get(ID).debt(A));
        assertEquals(-1, ledger.get(ID).workUnits(A, 2));
        visit(ledger, 10, B, 3);
        assertEquals(3, ledger.get(ID).knownDebt(A, 10));
        assertEquals(-1, ledger.get(ID).units(A, 10));
        for (long day = 10; day <= 15; day++) visit(ledger, day, A, 0);
        assertEquals(12, ledger.get(ID).debt(A));
        ledger = roundTrip(ledger);
        for (int step = 1; step <= 4; step++) {
            long day = 15 + step;
            visit(ledger, day, A, 3);
            assertEquals(12 - step * 3, ledger.get(ID).debt(A));
            assertEquals(3, ledger.get(ID).units(A, day));
            assertEquals(step - 1, ledger.get(ID).workUnits(A, day));
        }
        assertEquals(0, ledger.get(ID).knownDebt(A, 19));
        assertEquals(-1, ledger.get(ID).knownDebt(A, 20));
        assertTrue(ledger.get(ID).nutrition().isEmpty());
    }

    @Test
    void preparesBeforeDebitAndRejectsDuplicateOrStalePublication() {
        var ledger = enabled();
        var original = ledger.get(ID);
        assertThrows(IllegalArgumentException.class, () -> ledger.prepareMeal(original, 1, A, 4));
        assertThrows(IllegalArgumentException.class, () -> ledger.prepareMeal(original, 1, A, -1));
        var prepared = ledger.prepareMeal(original, 1, A, 1);
        var stale = ledger.prepareMeal(original, 1, B, 0);
        assertSame(original, ledger.get(ID));
        prepared.publish();
        assertEquals(1, ledger.get(ID).units(A, 1));
        assertEquals(2, ledger.get(ID).debt(A));
        assertThrows(IllegalStateException.class, prepared::publish);
        assertThrows(IllegalStateException.class, stale::publish);
        assertEquals(-1, ledger.get(ID).units(B, 1));
        assertThrows(IllegalArgumentException.class, () -> ledger.prepareMeal(ledger.get(ID), 1, A, 3));
        var moved = ledger.prepareMeal(ledger.get(ID), 1, B, 3);
        assertTrue(ledger.enable(SETTLEMENT, SECOND));
        assertThrows(IllegalStateException.class, moved::publish);
    }

    @Test
    void rejectsDuplicateAndCorruptObservationsAndIncompleteAlphaSchema() {
        var ledger = enabled();
        visit(ledger, 1, A, 0);
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var entries = saved.getAsJsonArray("rations");
        var entry = entries.get(0).getAsJsonObject();
        var meals = entry.getAsJsonArray("meals");
        var row = meals.get(0).getAsJsonObject();
        row.addProperty("units", 4);
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        row.addProperty("units", 0);
        meals.add(row.deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        meals.remove(1);
        var nutrition = entry.getAsJsonArray("nutrition");
        nutrition.get(0).getAsJsonObject().addProperty("debt", 13);
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        nutrition.get(0).getAsJsonObject().addProperty("debt", 3);
        entries.add(entry.deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        entries.remove(1);
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).result().isPresent());
        entry.remove("meals");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
    }

    @Test
    void dayBoundaryExpiresObservationsButPreservesDebtAndRefusesBackdatedVisits() {
        var ledger = enabled();
        visit(ledger, 1, A, 0);
        visit(ledger, 1, B, 3);
        var prepared = ledger.prepareMeal(ledger.get(ID), 2, A, 3);
        assertTrue(ledger.advanceDay(3));
        assertEquals(3, ledger.get(ID).day());
        assertTrue(ledger.get(ID).meals().isEmpty());
        assertEquals(3, ledger.get(ID).debt(A));
        assertEquals(-1, ledger.get(ID).units(B, 3));
        assertFalse(ledger.due(ledger.get(ID), 1, B));
        assertFalse(ledger.due(ledger.get(ID), 2, A));
        assertThrows(IllegalStateException.class, prepared::publish);
        assertFalse(ledger.advanceDay(3));
        assertFalse(ledger.advanceDay(2));
        assertThrows(IllegalArgumentException.class, () -> ledger.advanceDay(-1));
        var restored = roundTrip(ledger);
        assertFalse(restored.due(restored.get(ID), 2, A));
        visit(restored, 3, A, 3);
        assertEquals(0, restored.get(ID).debt(A));
        assertFalse(restored.due(restored.get(ID), 3, A));
    }

    @Test
    void assistedMealBelongsToInfantAndDoesNotUseParentsDailyEntitlement() {
        var ledger = enabled();
        var infant = new UUID(0, 12);
        var parent = A;
        visit(ledger, 1, parent, 3);
        var receipt = ledger.get(ID);
        assertTrue(ledger.due(receipt, 1, infant));
        ledger.prepareMeal(receipt, 1, infant, 1).publish();
        assertEquals(3, ledger.get(ID).units(parent, 1));
        assertEquals(0, ledger.get(ID).debt(parent));
        assertEquals(1, ledger.get(ID).units(infant, 1));
        assertEquals(2, ledger.get(ID).debt(infant));
        assertFalse(ledger.due(ledger.get(ID), 1, infant));
        assertFalse(ledger.due(ledger.get(ID), 1, parent));
        assertEquals(-1, ledger.get(ID).units(B, 1));
        var restored = roundTrip(ledger);
        assertFalse(restored.due(restored.get(ID), 1, infant));
        assertEquals(4, restored.get(ID).consumed());
    }

    @Test
    void farmProductionUsesBootstrapOnlyBeforeExplicitFoodAssignment() {
        var ledger = new MinecraftFoodRations();
        var outside = new BlockPoint(33, 64, 4);
        assertEquals(FIRST, ledger.productionStock(SETTLEMENT, null, FIRST));
        assertNull(ledger.productionStock(SETTLEMENT, null, outside));
        assertNull(ledger.productionStock(SETTLEMENT, null, null));
        assertTrue(ledger.enable(SETTLEMENT, SECOND));
        var authorized = ledger.get(ID);
        assertEquals(SECOND, ledger.productionStock(SETTLEMENT, authorized, FIRST));
        assertEquals(SECOND, ledger.productionStock(SETTLEMENT, authorized, null));
        assertNull(ledger.productionStock(SETTLEMENT, null, FIRST));
        var foreign = new Settlement(ID, B, SETTLEMENT.dimension(), PLOT, new Revision(1));
        assertNull(ledger.productionStock(foreign, authorized, FIRST));
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        assertNull(ledger.productionStock(SETTLEMENT, authorized, SECOND));
        assertEquals(FIRST, ledger.productionStock(SETTLEMENT, ledger.get(ID), SECOND));
        var restored = roundTrip(ledger);
        assertNull(restored.productionStock(SETTLEMENT, ledger.get(ID), SECOND));
        assertEquals(FIRST, restored.productionStock(SETTLEMENT, restored.get(ID), SECOND));
    }
}
