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
    private static final BlockPoint FIRST = new BlockPoint(3, 64, 4);
    private static final BlockPoint SECOND = new BlockPoint(5, 64, 4);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32));
    private static final Settlement SETTLEMENT = new Settlement(ID, OWNER,
            new NamespacedId("minecraft", "overworld"), PLOT, new Revision(1));

    @Test
    void persistsDailyShortageAndDoesNotRepeatRecordedDay() {
        var ledger = new MinecraftFoodRations();
        assertNull(ledger.get(ID));
        assertFalse(ledger.due(null, 1));
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        var first = ledger.get(ID);
        assertTrue(first.matches(SETTLEMENT, FIRST));
        assertFalse(first.matches(SETTLEMENT, SECOND));
        assertTrue(ledger.due(first, 9));
        ledger.record(first, 9, 12, 8);
        assertFalse(ledger.due(first, 10));
        var encoded = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var receipt = restored.get(ID);
        assertEquals(9, receipt.day());
        assertEquals(12, receipt.demand());
        assertEquals(8, receipt.consumed());
        assertFalse(restored.due(receipt, 9));
        assertFalse(restored.due(receipt, 8));
        assertTrue(restored.due(receipt, 10));
        assertThrows(IllegalArgumentException.class, () -> restored.record(receipt, 9, 12, 8));
        assertThrows(IllegalArgumentException.class, () -> restored.record(receipt, 10, 12, 13));
        assertTrue(restored.enable(SETTLEMENT, SECOND));
        var moved = restored.get(ID);
        assertTrue(moved.matches(SETTLEMENT, SECOND));
        assertFalse(restored.due(moved, 9));
        assertTrue(restored.due(moved, 10));
        restored.record(moved, 10, 12, 0);
        assertEquals(0, restored.get(ID).consumed());
    }

    @Test
    void rejectsDuplicateSavedReceipts() {
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        var encoded = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var entries = encoded.getAsJsonArray("rations");
        entries.add(entries.get(0).deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
    }

    @Test
    void savedRationRosterPreservesIndividualSharesAndExpiresWithDay() {
        var ledger = new MinecraftFoodRations();
        var a = new UUID(0, 10);
        var b = new UUID(0, 11);
        var roster = java.util.List.of(a, b);
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        var receipt = ledger.get(ID);
        assertTrue(ledger.canAllocate(receipt, 2, roster));
        assertFalse(ledger.canAllocate(receipt, 2, java.util.List.of(b, a)));
        ledger.record(receipt, 2, 6, 3, roster);
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        var result = restored.get(ID);
        assertEquals(2, result.units(a, 2));
        assertEquals(1, result.units(b, 2));
        assertEquals(-1, result.units(new UUID(0, 12), 2));
        assertEquals(-1, result.units(a, 3));
        assertTrue(restored.enable(SETTLEMENT, SECOND));
        assertEquals(2, restored.get(ID).units(a, 2));
        restored.record(restored.get(ID), 3, 6, 3, roster);
        assertEquals(1, restored.get(ID).units(a, 3));
        assertEquals(2, restored.get(ID).units(b, 3));
        assertFalse(restored.due(restored.get(ID), 3));
    }

    @Test
    void cumulativeDeficitPersistsAndRecoversOnlyOnConfirmedRations() {
        var ledger = new MinecraftFoodRations();
        var resident = new UUID(0, 10);
        var roster = java.util.List.of(resident);
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        ledger.record(ledger.get(ID), 1, 3, 0, roster);
        assertEquals(3, ledger.get(ID).debt(resident));
        assertEquals(0, ledger.get(ID).workUnits(resident, 1));
        assertEquals(-1, ledger.get(ID).workUnits(resident, 2));
        ledger.record(ledger.get(ID), 10, 3, 0, roster);
        assertEquals(6, ledger.get(ID).debt(resident), "unobserved days must not accrue");
        for (long day = 11; day <= 15; day++) {
            ledger.record(ledger.get(ID), day, 3, 0, roster);
        }
        assertEquals(12, ledger.get(ID).debt(resident));
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(12, restored.get(ID).debt(resident));
        assertTrue(restored.enable(SETTLEMENT, SECOND));
        assertEquals(12, restored.get(ID).debt(resident));
        assertThrows(IllegalArgumentException.class, () -> restored.record(restored.get(ID), 15, 3, 3, roster));
        for (int step = 1; step <= 4; step++) {
            long day = 15 + step;
            restored.record(restored.get(ID), day, 3, 3, roster);
            assertEquals(12 - step * 3, restored.get(ID).debt(resident));
            assertEquals(3, restored.get(ID).units(resident, day), "actual allocation remains unchanged");
            assertEquals(step - 1, restored.get(ID).workUnits(resident, day));
        }
        assertTrue(restored.get(ID).nutrition().isEmpty());
    }

    @Test
    void nutritionSurvivesOtherSettlementRosterPruningAndClearsDepartedResidents() {
        var ledger = new MinecraftFoodRations();
        var resident = new UUID(0, 10);
        var otherResident = new UUID(0, 11);
        var other = new Settlement(new UUID(0, 20), OWNER,
                new NamespacedId("minecraft", "overworld"), PLOT, new Revision(1));
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        assertTrue(ledger.enable(other, SECOND));
        ledger.record(ledger.get(ID), 1, 3, 0, java.util.List.of(resident));
        ledger.record(ledger.get(other.id()), 2, 3, 3, java.util.List.of(otherResident));
        assertTrue(ledger.get(ID).roster().isEmpty());
        assertEquals(3, ledger.get(ID).debt(resident));
        assertEquals(-1, ledger.get(ID).workUnits(resident, 2));
        var newcomer = new UUID(0, 12);
        ledger.record(ledger.get(ID), 3, 3, 2, java.util.List.of(newcomer));
        assertEquals(0, ledger.get(ID).debt(resident));
        assertEquals(1, ledger.get(ID).debt(newcomer));
    }

    @Test
    void rejectsCorruptNutritionAndIncompleteAlphaSchema() {
        var ledger = new MinecraftFoodRations();
        var resident = new UUID(0, 10);
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        ledger.record(ledger.get(ID), 1, 3, 0, java.util.List.of(resident));
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var entry = saved.getAsJsonArray("rations").get(0).getAsJsonObject();
        var nutrition = entry.getAsJsonArray("nutrition");
        var row = nutrition.get(0).getAsJsonObject();
        row.addProperty("debt", 13);
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        row.addProperty("debt", 3);
        nutrition.add(row.deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        entry.remove("nutrition");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
        nutrition.remove(1);
        entry.add("nutrition", nutrition);
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).result().isPresent());
        entry.remove("roster");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).error().isPresent());
    }

    @Test
    void knownDebtNeverMistakesUnknownMembershipForFullRecovery() {
        var ledger = new MinecraftFoodRations();
        var resident = new UUID(0, 10);
        var other = new UUID(0, 11);
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        assertEquals(-1, ledger.get(ID).knownDebt(resident, 0));
        ledger.record(ledger.get(ID), 1, 3, 0, java.util.List.of(resident));
        assertEquals(3, ledger.get(ID).knownDebt(resident, 1));
        assertEquals(3, ledger.get(ID).knownDebt(resident, 2));
        assertEquals(-1, ledger.get(ID).knownDebt(other, 1));
        ledger.record(ledger.get(ID), 2, 3, 3, java.util.List.of(resident));
        assertEquals(0, ledger.get(ID).knownDebt(resident, 2));
        assertEquals(-1, ledger.get(ID).knownDebt(resident, 3));
    }

    @Test
    void preparedReceiptDoesNotPublishUntilConfirmedAndRejectsStaleOrRepeatedPublication() {
        var ledger = new MinecraftFoodRations();
        var resident = new UUID(0, 10);
        var roster = java.util.List.of(resident);
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        var original = ledger.get(ID);
        assertThrows(IllegalArgumentException.class, () -> ledger.prepare(original, 1, 3, 4, roster));
        var prepared = ledger.prepare(original, 1, 3, 1, roster);
        var stale = ledger.prepare(original, 1, 3, 0, roster);
        assertSame(original, ledger.get(ID));
        prepared.publish();
        assertEquals(1, ledger.get(ID).units(resident, 1));
        assertEquals(2, ledger.get(ID).debt(resident));
        assertThrows(IllegalStateException.class, prepared::publish);
        assertThrows(IllegalStateException.class, stale::publish);
        assertEquals(1, ledger.get(ID).consumed());
    }
}
